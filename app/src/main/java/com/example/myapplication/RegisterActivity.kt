package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.myapplication.data.RemoteRepository
import com.example.myapplication.data.SignUpResult
import com.example.myapplication.data.readableMessage
import com.example.myapplication.databinding.ActivityRegisterBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class RegisterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRegisterBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val campuses = listOf(
            getString(R.string.campus_kemanggisan),
            getString(R.string.campus_alam_sutera),
            getString(R.string.campus_bekasi)
        )
        binding.actvCampus.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, campuses))
        binding.actvCampus.setText(campuses.first(), false)

        val clearErrorOnEdit = listOf(
            binding.etFullName,
            binding.etNim,
            binding.etEmail,
            binding.etMajor,
            binding.etPassword,
            binding.etConfirmPassword
        )
        clearErrorOnEdit.forEach { field -> field.doAfterTextChanged { hideError() } }

        binding.etConfirmPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptRegister()
                true
            } else {
                false
            }
        }

        binding.btnRegister.setOnClickListener { attemptRegister() }
        binding.btnGoLogin.setOnClickListener { finish() }
    }

    private fun attemptRegister() {
        val fullName = binding.etFullName.text?.toString()?.trim().orEmpty()
        val nim = binding.etNim.text?.toString()?.trim().orEmpty()
        val email = binding.etEmail.text?.toString()?.trim().orEmpty()
        val campus = binding.actvCampus.text?.toString()?.trim().orEmpty()
            .ifBlank { getString(R.string.campus_kemanggisan) }
        val major = binding.etMajor.text?.toString()?.trim().orEmpty()
        val password = binding.etPassword.text?.toString().orEmpty()
        val confirmPassword = binding.etConfirmPassword.text?.toString().orEmpty()

        if (fullName.isEmpty() || nim.isEmpty() || email.isEmpty() || major.isEmpty() || password.isEmpty()) {
            showError("Please fill in all required fields.")
            return
        }

        if (!nim.all { it.isDigit() } || nim.length !in 8..12) {
            showError("Student ID (NIM) must be 8–12 digits.")
            return
        }

        val isBinusEmail = email.endsWith("@binus.ac.id", ignoreCase = true) ||
            email.endsWith("@binus.edu", ignoreCase = true)
        if (!isBinusEmail) {
            showError("Please register with your BINUS email (@binus.ac.id or @binus.edu).")
            return
        }

        if (password.length < 6) {
            showError("Password must be at least 6 characters.")
            return
        }

        if (password != confirmPassword) {
            showError("Passwords do not match.")
            return
        }

        setLoading(true)
        lifecycleScope.launch {
            try {
                when (RemoteRepository.signUp(fullName, nim, email, campus, major, password)) {
                    SignUpResult.SIGNED_IN -> {
                        val intent = Intent(this@RegisterActivity, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                        startActivity(intent)
                        finish()
                    }
                    SignUpResult.CONFIRMATION_REQUIRED -> {
                        setLoading(false)
                        MaterialAlertDialogBuilder(this@RegisterActivity)
                            .setTitle("Verify Your Email")
                            .setMessage("Your account has been created! Please check $email to verify your account, then sign in.")
                            .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
                            .setCancelable(false)
                            .show()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setLoading(false)
                showError("Registration failed: ${e.readableMessage()}")
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progressRegister.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnRegister.isEnabled = !loading
        binding.btnGoLogin.isEnabled = !loading
    }

    private fun showError(msg: String) {
        binding.tvRegisterError.text = msg
        binding.tvRegisterError.visibility = View.VISIBLE
    }

    private fun hideError() {
        binding.tvRegisterError.visibility = View.GONE
    }
}
