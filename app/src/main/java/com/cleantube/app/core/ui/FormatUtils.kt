package com.cleantube.app.core.ui

import android.content.Context
import android.content.Intent
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

object FormatUtils {
    private val ptBrLocale = Locale.forLanguageTag("pt-BR")
    private val oneDecimalSymbols = DecimalFormatSymbols(ptBrLocale).apply {
        decimalSeparator = ','
        groupingSeparator = '.'
    }
    private val oneDecimalFormat = DecimalFormat("#.#", oneDecimalSymbols)

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "0:00"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }

    fun formatViewCount(views: Long): String {
        if (views < 0L) return ""
        return when {
            views >= 1_000_000_000L -> {
                val value = views / 1_000_000_000.0
                "${formatCompactDecimal(value)} bi"
            }
            views >= 1_000_000L -> {
                val value = views / 1_000_000.0
                "${formatCompactDecimal(value)} mi"
            }
            views >= 1_000L -> {
                val value = views / 1_000.0
                if (value >= 100.0) {
                    "${value.toLong()} mil"
                } else {
                    "${formatCompactDecimal(value)} mil"
                }
            }
            else -> views.toString()
        }
    }

    fun formatSubscriberCount(subs: Long): String {
        if (subs < 0L) return ""
        if (subs == 1L) return "1 inscrito"
        return "${formatViewCount(subs)} inscritos"
    }

    fun formatRelativeDate(epochMillis: Long?, fallbackText: String?): String {
        if (epochMillis != null && epochMillis > 0L) {
            val diffMs = (System.currentTimeMillis() - epochMillis).coerceAtLeast(0L)
            val minutes = diffMs / 60_000L
            val hours = minutes / 60L
            val days = hours / 24L
            val weeks = days / 7L
            val months = days / 30L
            val years = days / 365L

            return when {
                years >= 2 -> "há $years anos"
                years == 1L -> "há 1 ano"
                months >= 2 -> "há $months meses"
                months == 1L -> "há 1 mês"
                weeks >= 2 -> "há $weeks semanas"
                weeks == 1L -> "há 1 semana"
                days >= 2 -> "há $days dias"
                days == 1L -> "há 1 dia"
                hours >= 2 -> "há $hours horas"
                hours == 1L -> "há 1 hora"
                minutes >= 2 -> "há $minutes minutos"
                minutes == 1L -> "há 1 minuto"
                else -> "agora mesmo"
            }
        }
        return fallbackText?.trim().orEmpty()
    }

    fun formatVideoMetadata(
        channelName: String,
        viewCount: Long,
        uploadDateText: String?,
        isLive: Boolean
    ): String {
        val parts = mutableListOf<String>()
        if (channelName.isNotBlank()) {
            parts.add(channelName)
        }
        if (isLive) {
            if (viewCount >= 0L) {
                parts.add("${formatViewCount(viewCount)} assistindo")
            } else {
                parts.add("Ao vivo agora")
            }
        } else {
            if (viewCount >= 0L) {
                val formatted = formatViewCount(viewCount)
                val suffix = if (viewCount == 1L) "visualização" else "visualizações"
                parts.add("$formatted $suffix")
            }
            if (!uploadDateText.isNullOrBlank()) {
                parts.add(uploadDateText.trim())
            }
        }
        return parts.joinToString(" · ")
    }

    fun shareVideo(context: Context, title: String, url: String) {
        val shareText = if (title.isNotBlank()) "$title\n$url" else url
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        val chooser = Intent.createChooser(sendIntent, "Compartilhar vídeo").apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }

    private fun formatCompactDecimal(value: Double): String {
        return if (value >= 10.0 && (value % 1.0) < 0.05) {
            value.toLong().toString()
        } else {
            oneDecimalFormat.format(value)
        }
    }
}
