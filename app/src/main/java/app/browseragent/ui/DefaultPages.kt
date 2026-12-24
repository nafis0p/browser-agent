package app.browseragent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.browseragent.browser.BrowserController
import app.browseragent.browser.PageError

private data class ErrorTip(
    val icon: String,
    val fallback: String,
    val text: String,
)

/**
 * The built-in pages the browser shows instead of a broken web page: no network connection,
 * HTTP 404 not found, and site not found (the address cannot be resolved). The layout is
 * deliberately calm and self-contained, with the address, the main actions and a few helpful
 * ideas all visible without leaving the page.
 */
@Composable
internal fun ErrorPage(browser: BrowserController, err: PageError) {
    val cs = MaterialTheme.colorScheme
    val notFound = err.kind == "notfound"
    val siteNotFound = err.kind == "site"
    val missing = notFound || siteNotFound

    val eyebrow = when {
        notFound -> "ERROR 404"
        siteNotFound -> "SITE NOT FOUND"
        else -> "NO CONNECTION"
    }
    val title = when {
        notFound -> "Page not found"
        siteNotFound -> "Site not found"
        else -> "No internet connection"
    }
    val message = when {
        notFound ->
            "The page you asked for does not exist. It may have moved, been deleted, or the address might have a typo."
        siteNotFound ->
            "This site's address could not be found. Check the spelling, or the site may no longer exist."
        else ->
            "Check your Wi-Fi or mobile data, then try again. If you are online, the site may be temporarily unavailable."
    }
    val tips = when {
        notFound -> listOf(
            ErrorTip("search_in_page", "\ud83d\udd0d", "Check the address for typos."),
            ErrorTip("history", "\ud83d\udd52", "The page may have moved or been removed."),
            ErrorTip("open_in_app", "\u2197", "You can still open the site's own page below."),
        )
        siteNotFound -> listOf(
            ErrorTip("search_in_page", "\ud83d\udd0d", "Check the site's address for typos."),
            ErrorTip("globe", "\ud83c\udf10", "The site may have moved or been taken down."),
            ErrorTip("refresh", "\u21bb", "Try again in a moment if it was only a temporary problem."),
        )
        else -> listOf(
            ErrorTip("globe", "\ud83c\udf10", "Check that Wi-Fi or mobile data is on."),
            ErrorTip("refresh", "\u21bb", "Wait a moment and try reloading the page."),
            ErrorTip("sheild", "\ud83d\udee1\ufe0f", "If you use a VPN or a private DNS, try turning it off."),
        )
    }
    val displayUrl = shortUrl(err.url)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        cs.background,
                        cs.surfaceContainer,
                        cs.primaryContainer.copy(alpha = 0.42f),
                    ),
                ),
            ),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Hero badge: a soft halo behind a clear symbol (or the 404 itself).
                Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(116.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer.copy(alpha = 0.35f)),
                    )
                    Box(
                        Modifier
                            .size(88.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            notFound -> Text(
                                "404",
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Black,
                                color = cs.onPrimaryContainer,
                            )
                            siteNotFound -> AppIcon(
                                "globe",
                                size = 42.dp,
                                tint = cs.onPrimaryContainer,
                                fallback = "\ud83c\udf10",
                            )
                            else -> AppIcon(
                                "warning",
                                size = 42.dp,
                                tint = cs.onPrimaryContainer,
                                fallback = "!",
                            )
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))

                Surface(
                    shape = CircleShape,
                    color = cs.surfaceContainerHighest,
                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (missing) cs.primary else cs.error),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            eyebrow,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))

                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (displayUrl.isNotBlank()) {
                    Spacer(Modifier.height(18.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cs.surfaceContainerHighest),
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(
                                    if (notFound) "search_in_page" else "globe",
                                    size = 18.dp,
                                    tint = cs.onSurfaceVariant,
                                    fallback = if (notFound) "\ud83d\udd0d" else "\ud83c\udf10",
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "ADDRESS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                                Text(
                                    displayUrl,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = { browser.reload() },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    AppIcon("refresh", size = 20.dp, fallback = "\u21bb")
                    Spacer(Modifier.width(8.dp))
                    Text("Try again")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { browser.showHome() },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    AppIcon("home", size = 20.dp, fallback = "\u2302")
                    Spacer(Modifier.width(8.dp))
                    Text("Open start page")
                }
                if (notFound) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = { browser.dismissError() },
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        AppIcon("open_in_app", size = 18.dp, fallback = "\u2197")
                        Spacer(Modifier.width(6.dp))
                        Text("Show the site's own page")
                    }
                }

                Spacer(Modifier.height(22.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceContainerHigh,
                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon("info", size = 16.dp, tint = cs.primary, fallback = "i")
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (missing) "What you can do" else "Try this",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                        }
                        for (tip in tips) {
                            Row(verticalAlignment = Alignment.Top) {
                                Box(
                                    Modifier
                                        .padding(top = 1.dp)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(cs.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppIcon(
                                        tip.icon,
                                        size = 15.dp,
                                        tint = cs.onPrimaryContainer,
                                        fallback = tip.fallback,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    tip.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.weight(1f).padding(top = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
