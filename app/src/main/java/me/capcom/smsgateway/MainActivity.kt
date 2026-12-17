package me.capcom.smsgateway

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.CredentialManager
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import me.capcom.smsgateway.databinding.ActivityMainBinding
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.firebase.FirestoreSyncRepository
import me.capcom.smsgateway.modules.firebase.signOutUser
import me.capcom.smsgateway.modules.orchestrator.OrchestratorService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import me.capcom.smsgateway.ui.AuthFragment
import me.capcom.smsgateway.ui.HomeFragment
import me.capcom.smsgateway.ui.MessagesFragment
import me.capcom.smsgateway.ui.SettingsFragment
import org.koin.android.ext.android.inject

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var credentialManager: CredentialManager

    private val auth: FirebaseAuth? by lazy {
        if (FirebaseApp.getApps(this).isNotEmpty()) Firebase.auth else null
    }
    private val firestoreSync: FirestoreSyncRepository by inject()
    private val settings: SettingsHelper by inject()
    private val orchestrator: OrchestratorService by inject()
    private val eventBus: EventBus by inject()

    private var activeUserId: String? = null
    private var selectedNavId: Int = R.id.nav_home

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        updateAuthUi(firebaseAuth.currentUser?.uid)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        credentialManager = CredentialManager.create(this)

        if (settings.telegramEnabled && settings.telegramBotToken.isNotBlank() && !eventBus.telegramBotRunning.value) {
            runCatching { orchestrator.start() }
        }

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            val currentAuth = auth
            if (currentAuth != null && currentAuth.currentUser == null) {
                return@setOnItemSelectedListener false
            }
            selectedNavId = item.itemId
            when (item.itemId) {
                R.id.nav_home -> showFragment(HomeFragment())
                R.id.nav_messages -> showFragment(MessagesFragment())
                R.id.nav_settings -> showFragment(SettingsFragment())
                else -> return@setOnItemSelectedListener false
            }
            true
        }

        val currentAuth = auth
        if (currentAuth == null) {
            binding.bottomNavigation.visibility = View.VISIBLE
            if (savedInstanceState == null) {
                binding.bottomNavigation.selectedItemId = selectedNavId
                showFragment(HomeFragment())
            }
            invalidateOptionsMenu()
        } else {
            updateAuthUi(currentAuth.currentUser?.uid)
        }
    }

    override fun onStart() {
        super.onStart()
        auth?.addAuthStateListener(authStateListener)
    }

    override fun onStop() {
        auth?.removeAuthStateListener(authStateListener)
        super.onStop()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (auth?.currentUser != null) {
            menuInflater.inflate(R.menu.top_app_bar_menu, menu)
            return true
        }
        return false
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_sign_out) {
            signOutUser(
                credentialManager = credentialManager,
                scope = lifecycleScope,
                onBeforeSignOut = {
                    runOnUiThread {
                        orchestrator.stop()
                        activeUserId = null
                        binding.bottomNavigation.visibility = View.GONE
                        showFragment(AuthFragment())
                        invalidateOptionsMenu()
                    }
                }
            )
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun updateAuthUi(uid: String?) {
        if (auth == null) return
        if (uid.isNullOrBlank()) {
            if (activeUserId != null || supportFragmentManager.findFragmentById(R.id.fragmentContainer) !is AuthFragment) {
                activeUserId = null
                binding.bottomNavigation.visibility = View.GONE
                showFragment(AuthFragment())
                invalidateOptionsMenu()
            }
        } else if (activeUserId != uid) {
            activeUserId = uid
            binding.bottomNavigation.visibility = View.VISIBLE
            binding.bottomNavigation.selectedItemId = selectedNavId
            showFragment(HomeFragment())
            invalidateOptionsMenu()
            lifecycleScope.launch {
                firestoreSync.ensureUserProfile(settings.deviceId)
            }
        }
    }

    private fun showFragment(fragment: Fragment) {
        if (isFinishing || isDestroyed) return
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commitAllowingStateLoss()
    }
}
