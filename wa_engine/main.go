package main

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	qrcode "github.com/skip2/go-qrcode"
	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/store"
	"go.mau.fi/whatsmeow/store/sqlstore"
	"go.mau.fi/whatsmeow/types/events"
	_ "golang.org/x/crypto/x509roots/fallback"
	"google.golang.org/protobuf/proto"
	_ "modernc.org/sqlite"
)

type EngineState struct {
	mu               sync.RWMutex
	container        *sqlstore.Container
	client           *whatsmeow.Client
	dataDir          string
	connected        bool
	connecting       bool
	manualDisconnect bool
	connectGen       uint64
	qrCancel         context.CancelFunc
	connectedCh      chan struct{}
	qrDataURL        string
	pairingCode      string
	meJID            string
	meName           string
	lastError        string
}

var engine = &EngineState{
	connectedCh: make(chan struct{}),
}

func setupAndroidDNS() {
	var servers []string
	if raw := os.Getenv("ANDROID_DNS"); raw != "" {
		for _, part := range strings.Split(raw, ",") {
			ip := strings.TrimSpace(part)
			if ip != "" {
				if net.ParseIP(ip) != nil {
					if strings.Contains(ip, ":") {
						servers = append(servers, "["+ip+"]:53")
					} else {
						servers = append(servers, ip+":53")
					}
				}
			}
		}
	}
	servers = append(servers, "1.1.1.1:53", "8.8.8.8:53")

	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			d := &net.Dialer{Timeout: 4 * time.Second}
			var lastErr error
			for _, srv := range servers {
				conn, err := d.DialContext(ctx, network, srv)
				if err == nil {
					return conn, nil
				}
				lastErr = err
			}
			return nil, lastErr
		},
	}
}

func (e *EngineState) initStore() error {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.container != nil {
		return nil
	}
	if err := os.MkdirAll(e.dataDir, 0o755); err != nil {
		return err
	}
	dbPath := filepath.Join(e.dataDir, "whatsapp.db")
	dsn := fmt.Sprintf("file:%s?_pragma=foreign_keys(1)&_pragma=busy_timeout(5000)", dbPath)
	container, err := sqlstore.New(context.Background(), "sqlite", dsn, nil)
	if err != nil {
		return err
	}
	e.container = container
	return nil
}

func (e *EngineState) signalConnectedLocked() {
	if e.connectedCh != nil {
		select {
		case <-e.connectedCh:
			// already closed
		default:
			close(e.connectedCh)
		}
	}
}

func (e *EngineState) resetConnectedChLocked() {
	if e.connectedCh == nil {
		e.connectedCh = make(chan struct{})
		return
	}
	select {
	case <-e.connectedCh:
		e.connectedCh = make(chan struct{})
	default:
	}
}

func formatPairingCode(code string) string {
	clean := strings.TrimSpace(code)
	if len(clean) == 8 && !strings.Contains(clean, "-") {
		return clean[:4] + "-" + clean[4:]
	}
	return clean
}

func (e *EngineState) ensureClientLocked() (*whatsmeow.Client, error) {
	if e.client != nil {
		return e.client, nil
	}
	deviceStore, err := e.container.GetFirstDevice(context.Background())
	if err != nil {
		return nil, err
	}
	cli := whatsmeow.NewClient(deviceStore, nil)
	cli.EnableAutoReconnect = true
	cli.InitialAutoReconnect = true
	cli.AddEventHandler(func(evt interface{}) {
		switch v := evt.(type) {
		case *events.Connected:
			e.mu.Lock()
			e.connected = true
			e.connecting = false
			e.manualDisconnect = false
			e.qrDataURL = ""
			e.pairingCode = ""
			e.lastError = ""
			if cli.Store.ID != nil {
				e.meJID = cli.Store.ID.ToNonAD().String()
				if cli.Store.PushName != "" {
					e.meName = cli.Store.PushName
				} else {
					e.meName = e.meJID
				}
			}
			e.signalConnectedLocked()
			e.mu.Unlock()
			log.Printf("[wa_engine] Conectado como %s", e.meJID)
		case *events.PushNameSetting:
			e.mu.Lock()
			if cli.Store.PushName != "" {
				e.meName = cli.Store.PushName
			}
			e.mu.Unlock()
		case *events.Disconnected:
			e.mu.Lock()
			e.connected = false
			e.resetConnectedChLocked()
			shouldAutoReconnect := !e.manualDisconnect && cli.Store.ID != nil
			if shouldAutoReconnect {
				e.connecting = true
			}
			e.mu.Unlock()
			if shouldAutoReconnect {
				go func(targetCli *whatsmeow.Client) {
					time.Sleep(4 * time.Second)
					e.mu.RLock()
					stillNeed := !e.connected && !e.manualDisconnect && e.client == targetCli && targetCli.Store.ID != nil
					e.mu.RUnlock()
					if stillNeed {
						log.Printf("[wa_engine] Reintentando conexión automática con sesión guardada...")
						_ = targetCli.Connect()
					}
				}(cli)
			}
		case *events.LoggedOut:
			e.mu.Lock()
			e.connected = false
			e.connecting = false
			e.manualDisconnect = true
			e.resetConnectedChLocked()
			e.qrDataURL = ""
			e.pairingCode = ""
			e.meJID = ""
			e.meName = ""
			e.lastError = "Sesión cerrada en WhatsApp (" + v.PermanentDisconnectDescription() + ")."
			e.client = nil
			e.mu.Unlock()
			_ = e.resetDatabase()
		}
	})
	e.client = cli
	return cli, nil
}

func (e *EngineState) resetDatabase() error {
	e.mu.Lock()
	if e.qrCancel != nil {
		e.qrCancel()
		e.qrCancel = nil
	}
	if e.container != nil {
		_ = e.container.Close()
		e.container = nil
	}
	e.client = nil
	e.resetConnectedChLocked()
	e.mu.Unlock()
	for _, suffix := range []string{"", "-wal", "-shm"} {
		_ = os.Remove(filepath.Join(e.dataDir, "whatsapp.db"+suffix))
	}
	return e.initStore()
}

func (e *EngineState) startConnect(phoneNumber string) error {
	if err := e.initStore(); err != nil {
		return err
	}
	e.mu.Lock()
	if e.connected {
		e.mu.Unlock()
		return nil
	}
	// Si ya había un intento pendiente (QR o código previo), reiniciarlo limpiamente
	if e.qrCancel != nil {
		e.qrCancel()
		e.qrCancel = nil
	}
	if e.client != nil && e.client.Store.ID == nil && e.connecting {
		prevCli := e.client
		e.client = nil
		e.mu.Unlock()
		prevCli.Disconnect()
		e.mu.Lock()
	}

	cli, err := e.ensureClientLocked()
	if err != nil {
		e.mu.Unlock()
		return err
	}
	e.connectGen++
	gen := e.connectGen
	e.manualDisconnect = false
	e.connecting = true
	e.lastError = ""
	e.qrDataURL = ""
	e.pairingCode = ""
	e.resetConnectedChLocked()
	needsLogin := cli.Store.ID == nil
	e.mu.Unlock()

	if needsLogin {
		qrCtx, qrCancel := context.WithCancel(context.Background())
		e.mu.Lock()
		if e.connectGen != gen {
			e.mu.Unlock()
			qrCancel()
			return nil
		}
		e.qrCancel = qrCancel
		e.mu.Unlock()

		qrChan, err := cli.GetQRChannel(qrCtx)
		if err != nil {
			qrCancel()
			e.mu.Lock()
			if e.connectGen == gen {
				e.connecting = false
				e.lastError = err.Error()
			}
			e.mu.Unlock()
			return err
		}
		if err := cli.Connect(); err != nil {
			qrCancel()
			e.mu.Lock()
			if e.connectGen == gen {
				e.connecting = false
				e.lastError = "No se pudo conectar con WhatsApp: " + err.Error()
			}
			e.mu.Unlock()
			return err
		}

		go func() {
			defer qrCancel()
			pairRequested := false
			cleanPhone := cleanDigits(phoneNumber)
			for item := range qrChan {
				e.mu.RLock()
				stale := e.connectGen != gen
				e.mu.RUnlock()
				if stale {
					return
				}

				if item.Event == "code" {
					if cleanPhone != "" && !pairRequested {
						pairRequested = true
						pairCtx, pairCancel := context.WithTimeout(qrCtx, 25*time.Second)
						code, pErr := cli.PairPhone(pairCtx, cleanPhone, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
						pairCancel()

						e.mu.Lock()
						if e.connectGen != gen {
							e.mu.Unlock()
							return
						}
						if pErr != nil {
							e.lastError = "Error al pedir código: " + pErr.Error()
							e.connecting = false
							e.pairingCode = ""
							e.mu.Unlock()
							cli.Disconnect()
							return
						}
						e.pairingCode = formatPairingCode(code)
						e.qrDataURL = ""
						e.lastError = ""
						e.mu.Unlock()
					} else if cleanPhone == "" {
						png, qErr := qrcode.Encode(item.Code, qrcode.Medium, 280)
						e.mu.Lock()
						if e.connectGen == gen {
							if qErr != nil {
								e.lastError = qErr.Error()
							} else {
								e.qrDataURL = "data:image/png;base64," + base64.StdEncoding.EncodeToString(png)
								e.pairingCode = ""
								e.lastError = ""
							}
						}
						e.mu.Unlock()
					}
				} else {
					e.mu.Lock()
					if e.connectGen == gen {
						if item.Event != "success" {
							e.connecting = false
							e.qrDataURL = ""
							e.pairingCode = ""
							switch item.Event {
							case "timeout":
								e.lastError = "El código expiró antes de vincularse. Intenta solicitar uno nuevo."
							default:
								e.lastError = "Vinculación finalizada (" + item.Event + "). Inténtalo de nuevo."
							}
						}
					}
					e.mu.Unlock()
				}
			}
		}()
	} else {
		if cli.IsConnected() {
			cli.Disconnect()
		}
		if err := cli.Connect(); err != nil {
			e.mu.Lock()
			if e.connectGen == gen {
				e.connecting = false
				e.lastError = "No se pudo reconectar: " + err.Error()
			}
			e.mu.Unlock()
			return err
		}
	}
	return nil
}

func (e *EngineState) disconnect(logout bool) error {
	e.mu.Lock()
	cli := e.client
	e.connectGen++
	if e.qrCancel != nil {
		e.qrCancel()
		e.qrCancel = nil
	}
	e.connected = false
	e.connecting = false
	e.manualDisconnect = true
	e.qrDataURL = ""
	e.pairingCode = ""
	e.lastError = ""
	e.resetConnectedChLocked()
	if logout {
		e.meJID = ""
		e.meName = ""
		e.client = nil
	}
	e.mu.Unlock()

	if cli != nil {
		if logout {
			_ = cli.Logout(context.Background())
		} else {
			cli.Disconnect()
		}
	}
	if logout {
		return e.resetDatabase()
	}
	return nil
}

func (e *EngineState) statusPayload() map[string]interface{} {
	e.mu.RLock()
	defer e.mu.RUnlock()

	hasSession := e.client != nil && e.client.Store != nil && e.client.Store.ID != nil

	var qrVal interface{} = nil
	if e.qrDataURL != "" {
		qrVal = e.qrDataURL
	}
	var codeVal interface{} = nil
	if e.pairingCode != "" {
		codeVal = e.pairingCode
	}
	var jidVal interface{} = nil
	if e.meJID != "" {
		jidVal = e.meJID
	} else if hasSession {
		jidVal = e.client.Store.ID.ToNonAD().String()
	}
	var nameVal interface{} = nil
	if e.meName != "" {
		nameVal = e.meName
	} else if hasSession && e.client.Store.PushName != "" {
		nameVal = e.client.Store.PushName
	}
	var errVal interface{} = nil
	if e.lastError != "" {
		errVal = e.lastError
	}

	return map[string]interface{}{
		"running":           true,
		"connected":         e.connected,
		"connecting":        e.connecting,
		"has_saved_session": hasSession,
		"qr_data_url":       qrVal,
		"pairing_code":      codeVal,
		"me_jid":            jidVal,
		"me_name":           nameVal,
		"calibrated":        true,
		"schema": map[string]interface{}{
			"calibrated":  true,
			"outer_scope": "StickerMessage",
			"outer_tag":   26,
			"encoding":    "AudioMessage",
			"mimetype":    "audio/ogg; codecs=opus",
		},
		"last_error": errVal,
	}
}

type sendStickerReq struct {
	WebpPath        string  `json:"webp_path"`
	OggPath         string  `json:"ogg_path"`
	WebpB64         string  `json:"webp_b64"`
	OggB64          string  `json:"ogg_b64"`
	DurationSeconds float64 `json:"duration_seconds"`
	Width           uint32  `json:"width"`
	Height          uint32  `json:"height"`
	IsAnimated      *bool   `json:"is_animated"`
}

func (e *EngineState) ensureConnectedForSend(timeout time.Duration) (*whatsmeow.Client, error) {
	e.mu.RLock()
	cli := e.client
	connected := e.connected
	waitCh := e.connectedCh
	hasSession := cli != nil && cli.Store != nil && cli.Store.ID != nil
	e.mu.RUnlock()

	if connected && cli != nil && hasSession {
		return cli, nil
	}
	if !hasSession {
		return nil, errors.New("WhatsApp no está conectado. Vincula primero con código o QR.")
	}

	// Sesión guardada existe pero se desconectó momentáneamente: reconectar automáticamente
	if err := e.startConnect(""); err != nil {
		return nil, fmt.Errorf("no se pudo reconectar con WhatsApp: %w", err)
	}

	e.mu.RLock()
	if e.connected && e.client != nil {
		c := e.client
		e.mu.RUnlock()
		return c, nil
	}
	waitCh = e.connectedCh
	e.mu.RUnlock()

	select {
	case <-waitCh:
		e.mu.RLock()
		c := e.client
		ok := e.connected && c != nil && c.Store != nil && c.Store.ID != nil
		e.mu.RUnlock()
		if ok {
			return c, nil
		}
		return nil, errors.New("WhatsApp no completó la reconexión. Intenta nuevamente.")
	case <-time.After(timeout):
		return nil, errors.New("WhatsApp está reconectando. Espera unos segundos e inténtalo de nuevo.")
	}
}

func (e *EngineState) sendAudioSticker(req sendStickerReq) (map[string]interface{}, error) {
	cli, err := e.ensureConnectedForSend(10 * time.Second)
	if err != nil {
		return nil, err
	}

	var webpBytes, oggBytes []byte
	if req.WebpB64 != "" {
		webpBytes, err = base64.StdEncoding.DecodeString(req.WebpB64)
	} else if req.WebpPath != "" {
		webpBytes, err = os.ReadFile(req.WebpPath)
	} else {
		return nil, errors.New("Falta webp_path o webp_b64")
	}
	if err != nil {
		return nil, fmt.Errorf("error leyendo WebP: %w", err)
	}

	if req.OggB64 != "" {
		oggBytes, err = base64.StdEncoding.DecodeString(req.OggB64)
	} else if req.OggPath != "" {
		oggBytes, err = os.ReadFile(req.OggPath)
	} else {
		return nil, errors.New("Falta ogg_path o ogg_b64")
	}
	if err != nil {
		return nil, fmt.Errorf("error leyendo OGG: %w", err)
	}

	ctx, cancel := context.WithTimeout(context.Background(), 35*time.Second)
	defer cancel()

	stickerUp, err := cli.Upload(ctx, webpBytes, whatsmeow.MediaImage)
	if err != nil {
		return nil, fmt.Errorf("error subiendo WebP: %w", err)
	}
	audioUp, err := cli.Upload(ctx, oggBytes, whatsmeow.MediaAudio)
	if err != nil {
		return nil, fmt.Errorf("error subiendo OGG: %w", err)
	}

	secs := uint32(req.DurationSeconds + 0.5)
	if secs < 1 {
		secs = 3
	}
	nowUnix := time.Now().Unix()

	audioMsg := &waE2E.AudioMessage{
		URL:               proto.String(audioUp.URL),
		DirectPath:        proto.String(audioUp.DirectPath),
		MediaKey:          audioUp.MediaKey,
		FileEncSHA256:     audioUp.FileEncSHA256,
		FileSHA256:        audioUp.FileSHA256,
		FileLength:        proto.Uint64(audioUp.FileLength),
		Mimetype:          proto.String("audio/ogg; codecs=opus"),
		Seconds:           proto.Uint32(secs),
		PTT:               proto.Bool(false),
		MediaKeyTimestamp: proto.Int64(nowUnix),
	}

	w := req.Width
	if w == 0 {
		w = 512
	}
	h := req.Height
	if h == 0 {
		h = 512
	}
	isAnim := true
	if req.IsAnimated != nil {
		isAnim = *req.IsAnimated
	}

	stickerMsg := &waE2E.StickerMessage{
		URL:               proto.String(stickerUp.URL),
		DirectPath:        proto.String(stickerUp.DirectPath),
		MediaKey:          stickerUp.MediaKey,
		FileEncSHA256:     stickerUp.FileEncSHA256,
		FileSHA256:        stickerUp.FileSHA256,
		FileLength:        proto.Uint64(stickerUp.FileLength),
		Mimetype:          proto.String("image/webp"),
		Width:             proto.Uint32(w),
		Height:            proto.Uint32(h),
		IsAnimated:        proto.Bool(isAnim),
		MediaKeyTimestamp: proto.Int64(nowUnix),
		StickerSentTS:     proto.Int64(time.Now().UnixMilli()),
		Audio:             &waE2E.StickerMessage_AudioMessage{AudioMessage: audioMsg},
	}

	target := cli.Store.ID.ToNonAD()

	resp, err := cli.SendMessage(ctx, target, &waE2E.Message{StickerMessage: stickerMsg})
	if err != nil {
		return nil, fmt.Errorf("error enviando sticker con audio: %w", err)
	}

	return map[string]interface{}{
		"ok":          true,
		"message_id":  resp.ID,
		"target_jid":  target.String(),
		"outer_scope": "StickerMessage",
		"outer_tag":   26,
	}, nil
}

func cleanDigits(s string) string {
	var b strings.Builder
	for _, r := range s {
		if r >= '0' && r <= '9' {
			b.WriteRune(r)
		}
	}
	return b.String()
}

func writeJSON(w http.ResponseWriter, status int, payload interface{}) {
	raw, _ := json.Marshal(payload)
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	_, _ = w.Write(raw)
}

func main() {
	setupAndroidDNS()
	store.SetOSInfo("AudioStickerStudio", [3]uint32{1, 0, 0})

	dataDir := os.Getenv("WA_DATA_DIR")
	if dataDir == "" {
		dataDir = filepath.Join(os.TempDir(), "wa_engine_data")
	}
	port := os.Getenv("WA_PORT")
	if port == "" {
		port = "8766"
	}

	engine.dataDir = dataDir
	if err := engine.initStore(); err != nil {
		log.Fatalf("[wa_engine] error iniciando store: %v", err)
	}

	// Auto-resume saved session if available
	engine.mu.Lock()
	cli, err := engine.ensureClientLocked()
	hasSession := err == nil && cli.Store.ID != nil
	engine.mu.Unlock()
	if hasSession {
		go func() {
			if cErr := engine.startConnect(""); cErr != nil {
				log.Printf("[wa_engine] auto-connect error: %v", cErr)
			}
		}()
	}

	mux := http.NewServeMux()
	mux.HandleFunc("/status", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, 200, engine.statusPayload())
	})
	mux.HandleFunc("/connect", func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			PhoneNumber string `json:"phone_number"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		if cErr := engine.startConnect(body.PhoneNumber); cErr != nil {
			writeJSON(w, 400, map[string]string{"error": cErr.Error()})
			return
		}
		writeJSON(w, 200, engine.statusPayload())
	})
	mux.HandleFunc("/disconnect", func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Logout bool `json:"logout"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		if dErr := engine.disconnect(body.Logout); dErr != nil {
			writeJSON(w, 400, map[string]string{"error": dErr.Error()})
			return
		}
		writeJSON(w, 200, engine.statusPayload())
	})
	mux.HandleFunc("/send-audio-sticker", func(w http.ResponseWriter, r *http.Request) {
		var req sendStickerReq
		if decErr := json.NewDecoder(r.Body).Decode(&req); decErr != nil {
			writeJSON(w, 400, map[string]string{"error": "JSON inválido: " + decErr.Error()})
			return
		}
		res, sErr := engine.sendAudioSticker(req)
		if sErr != nil {
			writeJSON(w, 400, map[string]string{"error": sErr.Error()})
			return
		}
		writeJSON(w, 200, res)
	})

	addr := "127.0.0.1:" + port
	log.Printf("[wa_engine] Escuchando en http://%s (data=%s)", addr, dataDir)
	if err := http.ListenAndServe(addr, mux); err != nil {
		log.Fatalf("[wa_engine] server error: %v", err)
	}
}
