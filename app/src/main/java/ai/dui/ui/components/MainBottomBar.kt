package ai.dui.ui.components

import ai.dui.AppViewMode
import ai.dui.theme.AppColors
import ai.dui.theme.ClaudeTerracotta
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's bottom navigation bar: Chat · Files · Terminal · Preview.
 *
 * The selected tab gets the accent pill behind its icon and an accent label (the look the Chat tab has);
 * every other tab uses the same layout with a muted icon/label, so all tabs share one style.
 * Browser opens the app's tabbed browser (AppViewMode.BROWSER); Preview opens the running project's
 * local build in a loopback-only WebView (AppViewMode.PREVIEW).
 */
@Composable
fun MainBottomBar(
    currentViewMode: AppViewMode,
    onSelect: (AppViewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple("Chat", Icons.Outlined.ChatBubbleOutline, AppViewMode.CHAT),
        Triple("Files", Icons.Outlined.FolderOpen, AppViewMode.FILES),
        Triple("Terminal", Icons.Outlined.Terminal, AppViewMode.TERMINAL),
        Triple("Browser", Icons.Outlined.Language, AppViewMode.BROWSER),
        Triple("Preview", Icons.Outlined.PlayCircle, AppViewMode.PREVIEW)
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(AppColors.card)
    ) {
        // thin hairline that separates the bar from the screen content
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (label, icon, mode) ->
                BottomBarItem(
                    label = label,
                    icon = icon,
                    selected = currentViewMode == mode,
                    onClick = { if (currentViewMode != mode) onSelect(mode) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun BottomBarItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = ClaudeTerracotta
    val contentColor =
        if (selected) accent else AppColors.textSecondary
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(46.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) accent.copy(alpha = 0.20f) else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
