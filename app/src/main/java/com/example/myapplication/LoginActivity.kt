package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.myapplication.data.AppRepository
import com.example.myapplication.data.RemoteRepository
import com.example.myapplication.data.readableMessage
import com.example.myapplication.databinding.ActivityLoginBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        binding.etNim.doAfterTextChanged { hideError() }
        binding.etPassword.doAfterTextChanged { hideError() }

        binding.etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptSignIn()
                true
            } else {
                false
            }
        }

        binding.btnSignIn.setOnClickListener { attemptSignIn() }

        binding.btnSso.setOnClickListener {
            showError("BINUS SSO is not available yet. Please sign in with your BINUS email.")
        }

        binding.btnGoRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }

        binding.btnForgotPassword.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.login_forgot_password)
                .setMessage("Please reset your student account password through BINUS Maya or BINUS SSO portal.")
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun attemptSignIn() {
        val identifier = binding.etNim.text?.toString()?.trim().orEmpty()
        val password = binding.etPassword.text?.toString().orEmpty()

        if (identifier.isEmpty() || password.isEmpty()) {
            showError(getString(R.string.login_error_empty))
            return
        }

        if (!AppRepository.validateLogin(identifier, password)) {
            showError(getString(R.string.login_error_invalid))
            return
        }

        setLoading(true)
        lifecycleScope.launch {
            try {
                val email = if (identifier.contains("@")) {
                    identifier
                } else {
                    RemoteRepository.resolveEmailForNim(identifier)
                        ?: error("No account found for NIM $identifier. Please register first.")
                }
                RemoteRepository.signIn(email, password)
                val intent = Intent(this@LoginActivity, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                startActivity(intent)
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setLoading(false)
                showError("Sign in failed: ${e.readableMessage()}")
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progressLogin.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnSignIn.isEnabled = !loading
        binding.btnSso.isEnabled = !loading
    }

    private fun showError(msg: String) {
        binding.tvLoginError.text = msg
        binding.tvLoginError.visibility = View.VISIBLE
    }

    private fun hideError() {
        binding.tvLoginError.visibility = View.GONE
    }
}
