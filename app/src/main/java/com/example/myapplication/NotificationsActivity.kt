package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.myapplication.data.AppRepository
import com.example.myapplication.data.NotifType
import com.example.myapplication.data.RemoteRepository
import com.example.myapplication.data.readableMessage
import com.example.myapplication.databinding.ActivityNotificationsBinding
import com.example.myapplication.ui.NotificationAdapter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jan.supabase.realtime.RealtimeChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNotificationsBinding
    private lateinit var adapter: NotificationAdapter
    private var realtimeChannel: RealtimeChannel? = null
    private var selectedType: NotifType? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityNotificationsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        adapter = NotificationAdapter { notif ->
            if (notif.isUnread) {
                notif.isUnread = false
                renderNotifications()
                lifecycleScope.launch { runCatching { RemoteRepository.markNotificationRead(notif.id) } }
            }
            when {
                notif.relatedChatId != null -> {
                    val intent = Intent(this, ChatActivity::class.java).apply {
                        putExtra(ChatActivity.EXTRA_CHAT_ID, notif.relatedChatId)
                    }
                    startActivity(intent)
                }
                notif.relatedItemId != null -> {
                    val intent = Intent(this, ItemDetailActivity::class.java).apply {
                        putExtra(ItemDetailActivity.EXTRA_ITEM_ID, notif.relatedItemId)
                    }
                    startActivity(intent)
                }
            }
        }
        binding.rvNotifications.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }

        binding.btnMore.setOnClickListener { anchor ->
            val popup = PopupMenu(this, anchor)
            popup.menuInflater.inflate(R.menu.menu_notifications, popup.menu)
            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.action_mark_all_read -> {
                        AppRepository.markAllNotificationsRead()
                        renderNotifications()
                        lifecycleScope.launch { runCatching { RemoteRepository.markAllNotificationsRead() } }
                        Toast.makeText(this, "All notifications marked as read", Toast.LENGTH_SHORT).show()
                        true
                    }
                    R.id.action_notif_settings -> {
                        startActivity(Intent(this, NotificationsSettingsActivity::class.java))
                        true
                    }
                    else -> false
                }
            }
            popup.show()
        }

        binding.cgNotifFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            selectedType = when (checkedIds.firstOrNull()) {
                R.id.chip_notif_matches -> NotifType.MATCH
                R.id.chip_notif_messages -> NotifType.MESSAGE
                R.id.chip_notif_status -> NotifType.STATUS
                else -> null
            }
            renderNotifications()
        }

        binding.btnChangeCampus.setOnClickListener {
            val campuses = arrayOf(
                getString(R.string.campus_kemanggisan),
                getString(R.string.campus_alam_sutera),
                getString(R.string.campus_bekasi)
            )
            val currentIdx = campuses.indexOf(AppRepository.currentUser.campus).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.post_selected_campus)
                .setSingleChoiceItems(campuses, currentIdx) { dialog, which ->
                    dialog.dismiss()
                    val user = AppRepository.currentUser
                    lifecycleScope.launch {
                        runCatching { RemoteRepository.updateProfile(user.name, campuses[which]) }
                            .onSuccess {
                                user.campus = campuses[which]
                                updateCampusBanner()
                            }
                            .onFailure {
                                Toast.makeText(this@NotificationsActivity, "Couldn't change campus: ${it.readableMessage()}", Toast.LENGTH_LONG).show()
                            }
                    }
                }
                .show()
        }

        updateCampusBanner()
        renderNotifications()
        loadAndSubscribeNotifications()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            runCatching { RemoteRepository.loadNotifications() }
                .onSuccess { renderNotifications() }
        }
    }

    private fun loadAndSubscribeNotifications() {
        lifecycleScope.launch {
            runCatching { RemoteRepository.loadNotifications() }
                .onSuccess { renderNotifications() }
            runCatching {
                realtimeChannel = RemoteRepository.subscribeToNotifications(lifecycleScope) { notif ->
                    runOnUiThread {
                        if (AppRepository.notifications.none { it.id == notif.id }) {
                            AppRepository.notifications.add(0, notif)
                            renderNotifications()
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        val channelToClose = realtimeChannel
        realtimeChannel = null
        if (channelToClose != null) {
            CoroutineScope(Dispatchers.IO).launch {
                RemoteRepository.unsubscribeChannel(channelToClose)
            }
        }
        super.onDestroy()
    }

    private fun updateCampusBanner() {
        binding.tvPushCampus.text = "${AppRepository.currentUser.campus} Campus"
    }

    private fun renderNotifications() {
        val filtered = AppRepository.notifications.filter {
            selectedType == null || it.type == selectedType
        }
        adapter.submitList(filtered)
        binding.emptyState.root.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        binding.rvNotifications.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE
    }
}
