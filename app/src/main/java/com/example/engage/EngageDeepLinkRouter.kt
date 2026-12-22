package com.example.engage

import android.content.Intent
import com.example.model.AppNavigationPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import java.util.Locale

sealed interface EngageDeepLinkRoute {
    data class StudioStyle(val styleId: String) : EngageDeepLinkRoute
    data class StudioPage(val page: AppNavigationPage, val tagText: String? = null) : EngageDeepLinkRoute
    data class ViewSaved(val savedId: Long) : EngageDeepLinkRoute
    data object SignIn : EngageDeepLinkRoute
}

/**
 * Parses and dispatches `graffiti://` deep links emitted by Google Play Engage cards
 * (`graffiti://studio?style=...`, `graffiti://studio?page=...&tag=...`, `graffiti://view?id=...`,
 * `graffiti://signin`) for consumption by the active ViewModel / screen.
 */
object EngageDeepLinkRouter {
    private val _pendingRoute = MutableStateFlow<EngageDeepLinkRoute?>(null)
    val pendingRoute: StateFlow<EngageDeepLinkRoute?> = _pendingRoute.asStateFlow()

    fun parse(intent: Intent?): EngageDeepLinkRoute? {
        val uri = intent?.data ?: return null
        if (!uri.scheme.equals("graffiti", ignoreCase = true)) return null
        val host = uri.host?.lowercase(Locale.US) ?: return null

        return when (host) {
            "studio" -> {
                val styleId = uri.getQueryParameter("style")?.trim().orEmpty()
                if (styleId.isNotEmpty()) {
                    return EngageDeepLinkRoute.StudioStyle(styleId)
                }
                val rawPage = uri.getQueryParameter("page")?.trim()?.lowercase(Locale.US).orEmpty()
                val tagText = uri.getQueryParameter("tag")?.trim()?.takeIf { it.isNotEmpty() }
                val targetPage = when (rawPage) {
                    "freehand", "freehand_canvas" -> AppNavigationPage.FREEHAND_CANVAS
                    "wildstyle", "wildstyle_studio" -> AppNavigationPage.WILDSTYLE_STUDIO
                    "nano_banana", "nano_banana_ai" -> AppNavigationPage.NANO_BANANA_AI
                    else -> if (tagText != null) {
                        AppNavigationPage.WILDSTYLE_STUDIO
                    } else {
                        AppNavigationPage.NANO_BANANA_AI
                    }
                }
                EngageDeepLinkRoute.StudioPage(page = targetPage, tagText = tagText)
            }
            "view" -> {
                val savedId = uri.getQueryParameter("id")?.toLongOrNull()?.takeIf { it > 0L }
                    ?: return null
                EngageDeepLinkRoute.ViewSaved(savedId)
            }
            "signin" -> EngageDeepLinkRoute.SignIn
            else -> null
        }
    }

    fun dispatch(intent: Intent?): EngageDeepLinkRoute? {
        val route = parse(intent) ?: return null
        _pendingRoute.value = route
        return route
    }

    fun consume(): EngageDeepLinkRoute? = _pendingRoute.getAndUpdate { null }

    fun clear() {
        _pendingRoute.value = null
    }
}
