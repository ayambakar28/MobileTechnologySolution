package com.example.myapplication

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.myapplication.data.AppRepository
import com.example.myapplication.data.RemoteRepository
import com.example.myapplication.data.readableMessage
import com.example.myapplication.databinding.ActivitySplashBinding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private val animators = mutableListOf<ObjectAnimator>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        animateLoadingDots()
        lifecycleScope.launch {
            val minSplash = launch { delay(1300L) }
            var signedIn = runCatching { RemoteRepository.hasSession() }.getOrDefault(false)
            if (signedIn) {
                runCatching { RemoteRepository.loadAll() }.onFailure {
                    Log.e("Supabase", "Failed to load data", it)
                    AppRepository.items.clear()
                    // loadAll signs out when the account has no profile; offline keeps the session
                    signedIn = RemoteRepository.hasSession()
                    Toast.makeText(this@SplashActivity, "Couldn't load data: ${it.readableMessage()}", Toast.LENGTH_LONG).show()
                }
            }
            minSplash.join()
            navigate(signedIn)
        }
    }

    private fun navigate(signedIn: Boolean) {
        val nextIntent = when {
            !AppRepository.isOnboardingDone(this) -> Intent(this, OnboardingActivity::class.java)
            !signedIn -> Intent(this, LoginActivity::class.java)
            else -> Intent(this, MainActivity::class.java)
        }
        startActivity(nextIntent)
        finish()
    }

    private fun animateLoadingDots() {
        val count = binding.loadingDots.childCount
        for (i in 0 until count) {
            val dot = binding.loadingDots.getChildAt(i)
            val anim = ObjectAnimator.ofFloat(dot, "alpha", 0.35f, 1f).apply {
                duration = 500L
                startDelay = i * 160L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
            animators.add(anim)
        }
    }

    override fun onDestroy() {
        animators.forEach { it.cancel() }
        super.onDestroy()
    }
}
