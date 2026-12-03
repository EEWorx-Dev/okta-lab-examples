package com.example.oktalab

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.oktalab.config.LabConfig

/**
 * Step 18: an empty one-screen app. It only reads and checks the configuration; Step 19 adds sign-in.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        padContentBelowSystemBars(findViewById(R.id.root))
        output = findViewById(R.id.output)

        val config = labConfig()
        val problems = config.validate()
        output.text = if (problems.isEmpty()) "Config OK.\n\n${config.summary()}"
        else "Fix local.properties:\n- " + problems.joinToString("\n- ")
    }

    companion object {
        fun labConfig() = LabConfig(
            issuer = BuildConfig.ISSUER,
            clientId = BuildConfig.CLIENT_ID,
            signInRedirectUri = BuildConfig.SIGN_IN_REDIRECT_URI,
            signOutRedirectUri = BuildConfig.SIGN_OUT_REDIRECT_URI,
            scopes = LabConfig.parseScopes(BuildConfig.SCOPES),
            ordersApiBase = BuildConfig.ORDERS_API_BASE,
        )
    }
}
