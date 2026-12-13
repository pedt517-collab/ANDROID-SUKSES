package me.capcom.smsgateway.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.credentials.CredentialManager
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import me.capcom.smsgateway.databinding.FragmentAuthBinding
import me.capcom.smsgateway.modules.firebase.attemptAutoSignIn
import me.capcom.smsgateway.modules.firebase.onGoogleSignInClicked

class AuthFragment : Fragment() {
    private var _binding: FragmentAuthBinding? = null
    private val binding get() = _binding!!

    private lateinit var credentialManager: CredentialManager
    private var autoSignInAttempted = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAuthBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        credentialManager = CredentialManager.create(requireContext())

        binding.buttonGoogleSignIn.setOnClickListener {
            setLoading(true)
            binding.textAuthError.visibility = View.GONE
            onGoogleSignInClicked(
                context = requireContext(),
                credentialManager = credentialManager,
                onAuthSuccess = { setLoading(false) },
                onAuthError = { msg ->
                    setLoading(false)
                    showError(msg)
                },
                scope = viewLifecycleOwner.lifecycleScope,
                onAuthCancelled = { setLoading(false) }
            )
        }

        if (!autoSignInAttempted) {
            autoSignInAttempted = true
            setLoading(true)
            attemptAutoSignIn(
                context = requireContext(),
                credentialManager = credentialManager,
                onAuthSuccess = { setLoading(false) },
                onUnauthenticated = { setLoading(false) },
                scope = viewLifecycleOwner.lifecycleScope
            )
        }
    }

    private fun setLoading(loading: Boolean) {
        if (_binding == null) return
        binding.buttonGoogleSignIn.isEnabled = !loading
        binding.progressAuth.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun showError(message: String) {
        if (_binding == null) return
        binding.textAuthError.text = message
        binding.textAuthError.visibility = View.VISIBLE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
