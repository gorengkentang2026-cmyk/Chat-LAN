package com.lanchat.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.lanchat.app.R
import com.lanchat.app.model.ChatMessage
import com.lanchat.app.network.ImageUploader
import kotlinx.coroutines.CoroutineScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatAdapter(
    private val myUserId: String,
    private val serverBaseUrl: String,
    private val scope: CoroutineScope,
    private val onPhotoClick: (String) -> Unit,
    private val onVideoClick: (String) -> Unit,
    private val onMessageLongClick: (ChatMessage) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val items = mutableListOf<ChatMessage>()
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    companion object {
        private const val TYPE_SENT = 1
        private const val TYPE_RECEIVED = 2
        private const val TYPE_SYSTEM = 3
    }

    fun setMessages(list: List<ChatMessage>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun addMessage(msg: ChatMessage) {
        items.add(msg)
        notifyItemInserted(items.size - 1)
    }

    override fun getItemViewType(position: Int): Int {
        val m = items[position]
        return when {
            m.type == "system" -> TYPE_SYSTEM
            m.userId == myUserId -> TYPE_SENT
            else -> TYPE_RECEIVED
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_SENT -> SentVH(inf.inflate(R.layout.item_message_sent, parent, false))
            TYPE_RECEIVED -> ReceivedVH(inf.inflate(R.layout.item_message_received, parent, false))
            else -> SystemVH(inf.inflate(R.layout.item_message_system, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val msg = items[position]
        when (holder) {
            is SystemVH -> holder.tvSystem.text = msg.text
            is SentVH -> bindChatBubble(
                msg = msg,
                tvSender = null,
                layoutQuote = holder.layoutQuote,
                tvQuoteName = holder.tvQuoteName,
                tvQuoteText = holder.tvQuoteText,
                tvSticker = holder.tvSticker,
                tvText = holder.tvText,
                ivPhoto = holder.ivPhoto,
                tvVideoBadge = holder.tvVideoBadge,
                tvTime = holder.tvTime,
                tvReactions = holder.tvReactions,
                ivAvatar = holder.ivAvatar,
                bubbleContainer = holder.bubbleContainer
            )
            is ReceivedVH -> bindChatBubble(
                msg = msg,
                tvSender = holder.tvSender,
                layoutQuote = holder.layoutQuote,
                tvQuoteName = holder.tvQuoteName,
                tvQuoteText = holder.tvQuoteText,
                tvSticker = holder.tvSticker,
                tvText = holder.tvText,
                ivPhoto = holder.ivPhoto,
                tvVideoBadge = holder.tvVideoBadge,
                tvTime = holder.tvTime,
                tvReactions = holder.tvReactions,
                ivAvatar = holder.ivAvatar,
                bubbleContainer = holder.bubbleContainer
            )
        }
    }

    private fun bindChatBubble(
        msg: ChatMessage,
        tvSender: TextView?,
        layoutQuote: LinearLayout,
        tvQuoteName: TextView,
        tvQuoteText: TextView,
        tvSticker: TextView,
        tvText: TextView,
        ivPhoto: ImageView,
        tvVideoBadge: TextView,
        tvTime: TextView,
        tvReactions: TextView,
        ivAvatar: ImageView,
        bubbleContainer: View
    ) {
        tvSender?.text = msg.name.ifBlank { "Anonim" }

        if (msg.replyToId.isNotBlank() && msg.replyToText.isNotBlank()) {
            layoutQuote.visibility = View.VISIBLE
            tvQuoteName.text = msg.replyToName.ifBlank { "User" }
            tvQuoteText.text = msg.replyToText
        } else {
            layoutQuote.visibility = View.GONE
        }

        if (msg.sticker.isNotBlank()) {
            tvSticker.visibility = View.VISIBLE
            tvSticker.text = msg.sticker
        } else {
            tvSticker.visibility = View.GONE
        }

        tvText.visibility = if (msg.text.isNotBlank()) View.VISIBLE else View.GONE
        tvText.text = formatMentions(msg.text)
        tvTime.text = timeFormat.format(Date(msg.timestamp))
        ImageUploader.loadInto(scope, serverBaseUrl, msg.avatarUrl, ivAvatar)

        if (msg.imageUrl.isNotBlank()) {
            ivPhoto.visibility = View.VISIBLE
            ImageUploader.loadInto(scope, serverBaseUrl, msg.imageUrl, ivPhoto)
            ivPhoto.setOnClickListener { onPhotoClick(msg.imageUrl) }
        } else {
            ivPhoto.visibility = View.GONE
        }

        if (msg.videoUrl.isNotBlank()) {
            tvVideoBadge.visibility = View.VISIBLE
            tvVideoBadge.setOnClickListener { onVideoClick(msg.videoUrl) }
        } else {
            tvVideoBadge.visibility = View.GONE
        }

        val reactSummary = msg.reactions.entries
            .filter { it.value.isNotEmpty() }
            .joinToString("  ") { "${it.key} ${it.value.size}" }
        if (reactSummary.isNotEmpty()) {
            tvReactions.visibility = View.VISIBLE
            tvReactions.text = reactSummary
            tvReactions.setOnClickListener { onMessageLongClick(msg) }
        } else {
            tvReactions.visibility = View.GONE
        }

        bubbleContainer.setOnLongClickListener {
            onMessageLongClick(msg)
            true
        }
        bubbleContainer.setOnClickListener {
            onMessageLongClick(msg)
        }
    }

    private fun formatMentions(text: String): CharSequence {
        if (!text.contains("@")) return text
        val spannable = SpannableString(text)
        val regex = Regex("@[^\\s@#]+(?:\\s+[^\\s@#]+)?")
        regex.findAll(text).forEach { match ->
            spannable.setSpan(
                ForegroundColorSpan(Color.parseColor("#00E5FF")),
                match.range.first,
                match.range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                match.range.first,
                match.range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return spannable
    }

    class SentVH(v: View) : RecyclerView.ViewHolder(v) {
        val bubbleContainer: View = v.findViewById(R.id.bubbleContainer)
        val layoutQuote: LinearLayout = v.findViewById(R.id.layoutQuote)
        val tvQuoteName: TextView = v.findViewById(R.id.tvQuoteName)
        val tvQuoteText: TextView = v.findViewById(R.id.tvQuoteText)
        val tvSticker: TextView = v.findViewById(R.id.tvSticker)
        val tvText: TextView = v.findViewById(R.id.tvText)
        val ivPhoto: ImageView = v.findViewById(R.id.ivPhoto)
        val tvVideoBadge: TextView = v.findViewById(R.id.tvVideoBadge)
        val tvTime: TextView = v.findViewById(R.id.tvTime)
        val tvReactions: TextView = v.findViewById(R.id.tvReactions)
        val ivAvatar: ImageView = v.findViewById(R.id.ivAvatar)
    }

    class ReceivedVH(v: View) : RecyclerView.ViewHolder(v) {
        val bubbleContainer: View = v.findViewById(R.id.bubbleContainer)
        val tvSender: TextView = v.findViewById(R.id.tvSender)
        val layoutQuote: LinearLayout = v.findViewById(R.id.layoutQuote)
        val tvQuoteName: TextView = v.findViewById(R.id.tvQuoteName)
        val tvQuoteText: TextView = v.findViewById(R.id.tvQuoteText)
        val tvSticker: TextView = v.findViewById(R.id.tvSticker)
        val tvText: TextView = v.findViewById(R.id.tvText)
        val ivPhoto: ImageView = v.findViewById(R.id.ivPhoto)
        val tvVideoBadge: TextView = v.findViewById(R.id.tvVideoBadge)
        val tvTime: TextView = v.findViewById(R.id.tvTime)
        val tvReactions: TextView = v.findViewById(R.id.tvReactions)
        val ivAvatar: ImageView = v.findViewById(R.id.ivAvatar)
    }

    class SystemVH(v: View) : RecyclerView.ViewHolder(v) {
        val tvSystem: TextView = v.findViewById(R.id.tvSystem)
    }
}
