package com.maxrave.simpmusic

import android.app.Activity
import java.util.Locale
import org.koin.core.context.GlobalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.common.SELECTED_LANGUAGE
import androidx.core.os.LocaleListCompat
import android.view.animation.OvershootInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatDelegate
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Space
import android.widget.Toast
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

/** First-run screen: sign in with Google through Supabase (native Google ID token), or skip. */
class WelcomeActivity : Activity() {
    private fun t(
        id: String,
        en: String,
    ) = if (AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("en")) en else id

    private var loginButton: Button? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Choosing a language recreates the screen, so which page to show comes from storage.
        if (languageChosen()) showAccount() else showLanguage()
    }

    private fun languageChosen() = getSharedPreferences("language", MODE_PRIVATE).getBoolean("chosen", false)

    private fun px(dp: Int) = (dp * resources.displayMetrics.density).toInt()

    private fun label(
        value: String,
        size: Float,
        color: String,
        bold: Boolean = false,
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor(color))
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(0f, 1.1f)
    }

    private fun rounded(
        color: String,
        radius: Int,
        stroke: String? = null,
    ) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = px(radius).toFloat()
        if (stroke != null) setStroke(px(2), Color.parseColor(stroke))
    }

    /** Sinks a little under the finger and springs back. */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.pressable() {
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(OvershootInterpolator(3f)).start()
            }
            false
        }
    }

    private fun button(
        value: String,
        fill: String?,
        textColor: String,
        onClick: () -> Unit,
    ) = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.parseColor(textColor))
        stateListAnimator = null
        minHeight = px(54)
        background = fill?.let { rounded(it, 27) }
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onClick()
        }
        pressable()
    }

    private fun gap(height: Int) = Space(this).also { it.minimumHeight = px(height) }

    /** The mark at the top, the message and actions within thumb reach, each rising in turn. */
    private fun page(
        animate: Boolean,
        content: List<View>,
    ) {
        val column =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(24), px(32), px(24), px(20))
                addView(
                    ImageView(this@WelcomeActivity).apply { setImageDrawable(applicationInfo.loadIcon(packageManager)) },
                    LinearLayout.LayoutParams(px(56), px(56)),
                )
                addView(View(this@WelcomeActivity), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                content.forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
            }
        // A red glow behind the top, the same red as the app.
        val glow =
            GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(Color.parseColor("#3DFA2D48"), Color.TRANSPARENT)
                gradientRadius = px(320).toFloat()
                setGradientCenter(0.2f, 0.1f)
            }
        // Insets go on an outer frame, so they do not replace the column's own padding.
        setContentView(
            FrameLayout(this).apply {
                fitsSystemWindows = true
                setBackgroundColor(Color.parseColor("#0B0B0C"))
                addView(View(this@WelcomeActivity).apply { background = glow }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            },
        )
        if (!animate) return
        for (i in 0 until column.childCount) {
            val child = column.getChildAt(i)
            child.alpha = 0f
            child.translationY = px(20).toFloat()
            child
                .animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(i * 35L)
                .setDuration(240)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun showLanguage(
        indonesian: Boolean = Locale.getDefault().language.let { it == "id" || it == "in" },
        animate: Boolean = true,
    ) {
        fun choice(
            name: String,
            detail: String,
            selected: Boolean,
            pick: () -> Unit,
        ) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(18), px(16), px(18), px(16))
            background = if (selected) rounded("#24141A", 18, "#FA2D48") else rounded("#17171A", 18)
            addView(
                LinearLayout(this@WelcomeActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(name, 17f, "#FFFFFF", bold = true))
                    addView(label(detail, 13f, "#A2A2AA"))
                },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
            )
            val mark = label(if (selected) "✓" else "", 14f, "#FFFFFF", bold = true)
            mark.gravity = Gravity.CENTER
            mark.background = if (selected) rounded("#FA2D48", 13) else rounded("#17171A", 13, "#4A4A52")
            addView(mark, LinearLayout.LayoutParams(px(26), px(26)))
            isClickable = true
            isFocusable = true
            isSelected = selected
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                if (!selected) pick()
            }
            pressable()
        }

        page(
            animate,
            listOf(
                label(if (indonesian) "Pilih bahasa" else "Choose your language", 32f, "#FFFFFF", bold = true),
                gap(8),
                label(
                    if (indonesian) {
                        "Bahasa dapat diubah kapan saja melalui Pengaturan."
                    } else {
                        "You can change the language at any time in Settings."
                    },
                    15f,
                    "#B8B8BE",
                ),
                gap(24),
                choice("Bahasa Indonesia", if (indonesian) "Indonesia" else "Indonesian", indonesian) { showLanguage(true, false) },
                gap(10),
                choice("English", if (indonesian) "Inggris" else "United States", !indonesian) { showLanguage(false, false) },
                gap(24),
                button(if (indonesian) "Lanjutkan" else "Continue", "#FA2D48", "#FFFFFF") { useLanguage(indonesian) },
            ),
        )
    }

    private fun useLanguage(indonesian: Boolean) {
        val code = if (indonesian) "id-ID" else "en-US"
        getSharedPreferences("language", MODE_PRIVATE).edit().putBoolean("chosen", true).apply()
        CoroutineScope(Dispatchers.IO).launch {
            GlobalContext.get().get<DataStoreManager>().putString(SELECTED_LANGUAGE, code)
        }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(code))
        if (shouldShow(this)) showAccount() else finish()
    }

    private fun showAccount() {
        val login =
            button(t("Masuk dengan Google", "Sign in with Google"), "#FFFFFF", "#1F1F1F") { openGoogle() }.apply {
                // Official Google "G" asset, shown once res/drawable-nodpi/google_g.png exists.
                val logo = resources.getIdentifier("google_g", "drawable", packageName)
                if (logo != 0) {
                    val icon = getDrawable(logo)!!.apply { setBounds(0, 0, px(24), px(24)) }
                    setCompoundDrawables(icon, null, null, null)
                    setPadding(px(24), 0, px(24), 0)
                }
            }
        loginButton = login
        page(
            true,
            listOf(
                label(t("Musik Anda,\ndalam satu tempat.", "Your music,\nall in one place."), 32f, "#FFFFFF", bold = true),
                gap(12),
                label(
                    t(
                        "Masuk untuk menyimpan daftar putar, lagu yang disukai, dan riwayat Anda.",
                        "Sign in to save your playlists, liked songs and history.",
                    ),
                    15f,
                    "#B8B8BE",
                ),
                gap(24),
                login,
                gap(6),
                button(t("Lewati untuk saat ini", "Not now"), null, "#FFFFFF") { confirmSkip() },
            ),
        )
    }

    /** The button says what is happening while Google and the server answer. */
    private fun busy(working: Boolean) {
        loginButton?.apply {
            isEnabled = !working
            alpha = if (working) 0.7f else 1f
            text = if (working) t("Menghubungkan…", "Connecting…") else t("Masuk dengan Google", "Sign in with Google")
        }
    }

    private fun confirmSkip() {
        AlertDialog
            .Builder(this)
            .setTitle(t("Lewati proses masuk?", "Continue without signing in?"))
            .setMessage(
                t(
                    "Daftar putar hanya tersimpan di perangkat ini. Data dapat hilang jika aplikasi dihapus, " +
                        "data aplikasi dibersihkan, atau Anda berganti perangkat.",
                    "Playlists stay on this device only. They can be lost if the app is removed, its data is cleared " +
                        "or you change devices.",
                ),
            ).setNegativeButton(t("Kembali", "Back"), null)
            .setPositiveButton(t("Lewati", "Skip")) { _, _ -> done() }
            .show()
    }

    /** Google's native account picker, then the ID token is exchanged for a Supabase session. */
    private fun openGoogle() {
        busy(true)
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val hashed =
            MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
        val option = GetSignInWithGoogleOption.Builder(WEB_CLIENT_ID).setNonce(hashed).build()
        CredentialManager.create(this).getCredentialAsync(
            this,
            GetCredentialRequest.Builder().addCredentialOption(option).build(),
            null,
            mainExecutor,
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    val credential = result.credential
                    if (credential is CustomCredential &&
                        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                    ) {
                        exchange(GoogleIdTokenCredential.createFrom(credential.data).idToken, raw)
                    } else {
                        busy(false)
                        toast(t("Gagal masuk. Silakan coba lagi.", "Sign-in failed. Please try again."))
                    }
                }

                override fun onError(e: GetCredentialException) {
                    busy(false)
                    toast(t("Proses masuk dibatalkan atau gagal", "Sign-in was cancelled or failed") + ": ${e.message}")
                }
            },
        )
    }

    private fun exchange(idToken: String, nonce: String) {
        Thread {
            val result =
                runCatching {
                    val body =
                        JSONObject().put("provider", "google").put("id_token", idToken).put("nonce", nonce).toString()
                    val http = URL("$SUPABASE_URL/auth/v1/token?grant_type=id_token").openConnection() as HttpURLConnection
                    http.requestMethod = "POST"
                    http.connectTimeout = 15_000
                    http.readTimeout = 15_000
                    http.doOutput = true
                    http.setRequestProperty("apikey", SUPABASE_KEY)
                    http.setRequestProperty("Content-Type", "application/json")
                    http.outputStream.use { it.write(body.toByteArray()) }
                    check(http.responseCode == 200) { "HTTP ${http.responseCode}" }
                    JSONObject(http.inputStream.bufferedReader().use { it.readText() })
                }
            runOnUiThread {
                result
                    .onSuccess { session ->
                        val id = session.optJSONObject("user")?.optString("id").orEmpty()
                        val owner = prefs(this).getString("owner", null)
                        if (owner != null && id != owner) {
                            // Signing in would copy what is on this phone into a different account.
                            android.app.AlertDialog
                                .Builder(this)
                                .setTitle(t("Akun berbeda", "Different account"))
                                .setMessage(t("Perangkat ini menyimpan data milik akun lain (daftar putar, lagu yang disukai, dan riwayat). Jika dilanjutkan, data tersebut disalin ke akun ini.", "This device holds another account's playlists, likes and history. Continuing copies them into this account."))
                                .setNegativeButton(t("Batal", "Cancel")) { _, _ -> busy(false) }
                                .setPositiveButton(t("Lanjutkan", "Continue")) { _, _ -> finishSignIn(session, id) }
                                .setOnCancelListener { busy(false) }
                                .show()
                        } else {
                            finishSignIn(session, id)
                        }
                    }.onFailure {
                        busy(false)
                        toast(t("Gagal masuk. Silakan coba lagi.", "Sign-in failed. Please try again.") + " (${it.message})")
                    }
            }
        }.start()
    }

    private fun finishSignIn(
        it: JSONObject,
        id: String,
    ) {
        prefs(this)
            .edit()
            .putString("owner", id)
            .putString("access_token", it.getString("access_token"))
            .putString("refresh_token", it.getString("refresh_token"))
            .putString("google_avatar", it.optJSONObject("user")?.optJSONObject("user_metadata")?.optString("avatar_url"))
            .apply()
        publish(this)
        // MainActivity starts watching when it comes back to the front.
        RvxSync.start(this)
        loadName(applicationContext)
        toast(t("Berhasil masuk", "Signed in"))
        done()
    }

    private fun done() {
        prefs(this).edit().putBoolean(SEEN, true).apply()
        finish()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        // Both are public values by design; table access is protected by row level security.
        private const val SUPABASE_URL = "https://gnvrbxlsycdlapypeygs.supabase.co"
        private const val SUPABASE_KEY = "sb_publishable_ePWOloHzFEs1TGD4OUdjgg_FAXEM_pe"
        private const val WEB_CLIENT_ID = "97705656050-c9o4smpdvmhpciv7u9pqt2g0eckciavq.apps.googleusercontent.com"
        private const val SEEN = "welcome_done"

        private fun prefs(context: Context) = context.getSharedPreferences("account", Context.MODE_PRIVATE)

        /** Publishes the signed-in name, read from the stored Supabase token, to the shared UI. */
        fun publish(context: Context) {
            val token = prefs(context).getString("access_token", null)
            val chosen = prefs(context).getString("display_name", null)
            RvxAccount.name.value =
                token?.let {
                    runCatching {
                        val payload = String(Base64.decode(it.split(".")[1], Base64.URL_SAFE))
                        val json = JSONObject(payload)
                        json
                            .optJSONObject("user_metadata")
                            ?.optString("full_name")
                            .orEmpty()
                            .ifBlank { json.optString("email", "Akun Google") }
                            .let { google -> chosen ?: google }
                    }.getOrNull()
                }
        }

        /** A phone that just signed in has no profile name stored yet. */
        fun loadName(app: Context) {
            if (prefs(app).getString("refresh_token", null) == null || prefs(app).getString("display_name", null) != null) return
            Thread {
                runCatching {
                    val rows = org.json.JSONArray(RvxSync.request("GET", "/rest/v1/profiles?select=display_name", RvxSync.accessToken(app)))
                    val name = rows.getJSONObject(0).getString("display_name")
                    if (name.isNotBlank()) {
                        prefs(app).edit().putString("display_name", name).apply()
                        RvxAccount.name.value = name
                    }
                }
            }.start()
        }

        fun bind(context: Context) {
            val app = context.applicationContext
            RvxAccount.signIn = {
                app.startActivity(Intent(app, WelcomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            RvxAccount.signOut = {
                RvxSync.stop(app)
                prefs(app).edit().remove("access_token").remove("refresh_token").remove("display_name").remove("google_avatar").apply()
                publish(app)
            }
            RvxAccount.openProfile = {
                app.startActivity(Intent(app, ProfileActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            prefs(app).getString("access_token", null)?.let { token ->
                runCatching { prefs(app).edit().putString("owner", RvxSync.userId(token)).apply() }
            }
            publish(app)
            RvxSync.start(app)
            loadName(app)
        }

        fun shouldShow(context: Context) = !prefs(context).getBoolean(SEEN, false)
    }
}
