package com.example.ridernav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ridernav.navigation.SpeedReading

@Composable
fun ControlTile(title: String, subtitle: String?, icon: Control?, modifier: Modifier = Modifier,
                        selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val content = when {
        !enabled -> Color(0xFFA9B3BD)
        selected -> Color.White
        else -> Ink
    }
    Surface(onClick = onClick, enabled = enabled, modifier = modifier.height(64.dp),
        shape = RoundedCornerShape(16.dp), color = if (selected) Blue else FieldGrey, contentColor = content) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) ControlGlyph(icon, content, 20.dp)
            Column(Modifier.padding(start = if (icon != null) 12.dp else 0.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (subtitle != null) Text(subtitle, fontSize = 12.sp, maxLines = 1,
                    color = if (selected) Color(0xFFDCEBFF) else if (enabled) Muted else content)
            }
        }
    }
}

@Composable
fun MapControl(label: String, control: Control, click: () -> Unit,
                       modifier: Modifier = Modifier, highlighted: Boolean = false, color: Color? = null) {
    Surface(onClick = click, modifier = modifier.size(42.dp).semantics { contentDescription = label },
        shape = CircleShape, color = color ?: if (highlighted) Blue else Ink,
        contentColor = Color.White, shadowElevation = 4.dp) {
        Box(contentAlignment = Alignment.Center) { ControlGlyph(control, Color.White, 19.dp) }
    }
}

@Composable
fun SpeedBubble(kmh: Int?, modifier: Modifier) {
    val fast = SpeedReading.tooFast(kmh)
    Surface(modifier = modifier.size(50.dp).semantics { contentDescription = "Speed ${kmh ?: "unknown"} km/h" },
        shape = CircleShape, color = if (fast) Color(0xFFF08A24) else Color.White,
        contentColor = if (fast) Color.White else Ink, shadowElevation = 4.dp) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(kmh?.toString() ?: "–", fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp)
            Text("km/h", fontSize = 9.sp, lineHeight = 9.sp,
                color = if (fast) Color.White else Muted)
        }
    }
}

@Composable
fun Suggestion(icon: Control, title: String, subtitle: String, tint: Color = Ink,
                       onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Surface(color = Color.Transparent, shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(FieldGrey, CircleShape), contentAlignment = Alignment.Center) {
                ControlGlyph(icon, tint, 20.dp)
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = tint,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, fontSize = 14.sp, color = Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted)
}

@Composable
fun RouteRail(modifier: Modifier) {
    Canvas(modifier) {
        val x = size.width / 2
        val top = size.height * 0.25f
        val bottom = size.height * 0.75f
        val dash = 3.dp.toPx()
        drawLine(Color(0xFF9AA5B0), Offset(x, top), Offset(x, bottom), 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
        drawCircle(StartGreen, 6.dp.toPx(), Offset(x, top))
        drawCircle(Color.White, 2.5.dp.toPx(), Offset(x, top))
        drawCircle(EndRed, 6.dp.toPx(), Offset(x, bottom))
    }
}

/** "5 min ago", "3 h ago", "2 days ago". */
fun timeAgo(millis: Long): String {
    val minutes = (System.currentTimeMillis() - millis) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}
