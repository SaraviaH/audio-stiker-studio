package com.saraviah.audiostickerstudio

import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.MessageDigest
import java.util.Locale

object AccessGateManager {

    private const val PREFS_NAME = "audio_sticker_prefs"
    private const val KEY_UNLOCKED = "access_code_unlocked"
    private const val KEY_UPLOAD_AUDIO_UNLOCKED = "feature_upload_audio_unlocked"
    private const val KEY_VOICE_RECORD_UNLOCKED = "feature_voice_record_unlocked"

    private const val HASH_SALT = "ass_v2_salt::"
    private const val REQUIRED_CODE_SHA256 =
        "19b1ac96c94cc0289da64e3342920b8afb99175e8d57fea9d10bec16c89caa36"

    const val FEATURE_UPLOAD_AUDIO = "upload_audio"
    const val FEATURE_VOICE_RECORD = "voice_record"

    private const val UPLOAD_AUDIO_CODE_SHA256 =
        "ba7e68ba0cf2a907d00fe8d5540fa6f9f3d5e15ac6adde0213838fae083f2abc"
    private const val VOICE_RECORD_CODE_SHA256 =
        "ec06fdc3d8c68c24474437edf0d3e7d61ee371b854a152774e232abb5e754121"

    private fun hashCodeInput(rawInput: String): String {
        val normalized = HASH_SALT + rawInput.trim().lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun isUnlocked(context: Context): Boolean {
        if (!BuildConfig.REQUIRE_ACCESS_CODE) return true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_UNLOCKED, false)
    }

    fun isUploadAudioUnlocked(context: Context): Boolean {
        if (!BuildConfig.ENABLE_CUSTOM_AUDIO) return false
        if (!BuildConfig.REQUIRE_ACCESS_CODE) return true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_UPLOAD_AUDIO_UNLOCKED, false)
    }

    fun isVoiceRecordUnlocked(context: Context): Boolean {
        if (!BuildConfig.ENABLE_CUSTOM_AUDIO) return false
        if (!BuildConfig.REQUIRE_ACCESS_CODE) return true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_VOICE_RECORD_UNLOCKED, false)
    }

    fun verifyAndUnlock(context: Context, rawInput: String): Boolean {
        if (!BuildConfig.REQUIRE_ACCESS_CODE) return true
        val ok = hashCodeInput(rawInput) == REQUIRED_CODE_SHA256
        if (ok) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_UNLOCKED, true)
                .apply()
        }
        return ok
    }

    fun verifyAndUnlockFeature(context: Context, feature: String, rawInput: String): Boolean {
        if (!BuildConfig.ENABLE_CUSTOM_AUDIO) return false
        if (!BuildConfig.REQUIRE_ACCESS_CODE) return true
        val (expectedHash, prefKey) = when (feature) {
            FEATURE_UPLOAD_AUDIO -> UPLOAD_AUDIO_CODE_SHA256 to KEY_UPLOAD_AUDIO_UNLOCKED
            FEATURE_VOICE_RECORD -> VOICE_RECORD_CODE_SHA256 to KEY_VOICE_RECORD_UNLOCKED
            else -> return false
        }
        val ok = hashCodeInput(rawInput) == expectedHash
        if (ok) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(prefKey, true)
                .apply()
        }
        return ok
    }

    fun buildGateView(activity: Activity, onUnlocked: () -> Unit): View {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val scrollView = ScrollView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            isFillViewport = true
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.parseColor("#0C0C0E"))
        }

        val outerContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(24), dp(20), dp(24))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(26), dp(22), dp(24))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#161618"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#2A2A2F"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        // Avatar circular del creador (únicamente en esta ventana)
        val avatarSize = dp(116)
        val ringPad = dp(3)
        val avatarRing = FrameLayout(activity).apply {
            setPadding(ringPad, ringPad, ringPad, ringPad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1E1E24"))
                setStroke(dp(2), Color.parseColor("#3F3F46"))
            }
            layoutParams = LinearLayout.LayoutParams(avatarSize, avatarSize)
        }

        val avatarView = ImageView(activity).apply {
            setImageResource(R.drawable.creator_avatar)
            contentDescription = "Avatar de SaraviaH / shinju.n"
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        avatarRing.addView(avatarView)
        card.addView(avatarRing)

        card.addView(TextView(activity).apply {
            text = "Audio Sticker Studio"
            setTextColor(Color.parseColor("#F4F4F5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(16)
            }
        })

        card.addView(TextView(activity).apply {
            text = "Verificación de acceso · Solo una vez"
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(4)
            }
        })

        // Bloque de redes del creador
        val socialBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0C0C0E"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#2A2A2F"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(18)
            }
        }

        socialBox.addView(TextView(activity).apply {
            text = "Sígueme en TikTok como shinju.n o en GitHub como SaraviaH"
            setTextColor(Color.parseColor("#E4E4E7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        })

        val socialButtonsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
        }

        fun makeSocialPill(label: String, url: String, rightMarginDp: Int): Button {
            return Button(activity).apply {
                text = label
                isAllCaps = false
                setTextColor(Color.parseColor("#F4F4F5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                minHeight = 0
                minimumHeight = 0
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1F1F24"))
                    cornerRadius = dp(999).toFloat()
                    setStroke(dp(1), Color.parseColor("#3F3F46"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginEnd = dp(rightMarginDp)
                }
                setOnClickListener {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {
                    }
                }
            }
        }

        socialButtonsRow.addView(makeSocialPill("TikTok: @shinju.n", "https://www.tiktok.com/@shinju.n", 8))
        socialButtonsRow.addView(makeSocialPill("GitHub: SaraviaH", "https://github.com/SaraviaH", 0))
        socialBox.addView(socialButtonsRow)
        card.addView(socialBox)

        // Etiqueta + campo de código
        card.addView(TextView(activity).apply {
            text = "Código de inicialización"
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(18)
            }
        })

        val codeInput = EditText(activity).apply {
            hint = "Ingresa el código de acceso"
            setHintTextColor(Color.parseColor("#71717A"))
            setTextColor(Color.parseColor("#F4F4F5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0C0C0E"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#3F3F46"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
            }
        }
        card.addView(codeInput)

        val statusText = TextView(activity).apply {
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
        }
        card.addView(statusText)

        val verifyBtn = Button(activity).apply {
            text = "Verificar e iniciar"
            isAllCaps = false
            setTextColor(Color.parseColor("#0C0C0E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F4F4F5"))
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48),
            ).apply {
                topMargin = dp(14)
            }
        }
        card.addView(verifyBtn)

        var unlocking = false
        fun handleSubmit() {
            if (unlocking) return
            val entered = codeInput.text?.toString().orEmpty()
            if (verifyAndUnlock(activity, entered)) {
                unlocking = true
                codeInput.isEnabled = false
                verifyBtn.isEnabled = false
                statusText.visibility = View.VISIBLE
                statusText.setTextColor(Color.parseColor("#4ADE80"))
                statusText.text = "✓ Permiso concedido · Inicializando app..."

                try {
                    val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(codeInput.windowToken, 0)
                } catch (_: Exception) {
                }

                Handler(Looper.getMainLooper()).postDelayed({
                    onUnlocked()
                }, 900L)
            } else {
                statusText.visibility = View.VISIBLE
                statusText.setTextColor(Color.parseColor("#F87171"))
                statusText.text = "Código incorrecto. No tienes permiso para inicializar la app."
                ObjectAnimator.ofFloat(
                    codeInput,
                    "translationX",
                    0f, -18f, 18f, -12f, 12f, -6f, 6f, 0f
                ).setDuration(380L).start()
            }
        }

        verifyBtn.setOnClickListener { handleSubmit() }
        codeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                handleSubmit()
                true
            } else {
                false
            }
        }

        outerContainer.addView(card)
        scrollView.addView(outerContainer)
        return scrollView
    }
}
