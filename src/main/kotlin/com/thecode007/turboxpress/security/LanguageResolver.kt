package com.thecode007.turboxpress.security

import com.thecode007.turboxpress.security.decorator.PermissionDecorator
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.security.core.context.SecurityContextHolder

/**
 * Resolves the effective language ("ar" or "en") for the current request.
 *
 * Precedence:
 * 1. Explicit [explicitLanguage] parameter if provided and non-blank.
 * 2. Authenticated user's [PermissionDecorator.getPreferredLanguage] (from `users.preferred_language`).
 * 3. Spring's [LocaleContextHolder] (populated from `Accept-Language` header), defaulting to `"en"`.
 */
object LanguageResolver {

    fun resolveCurrentLanguage(explicitLanguage: String? = null): String {
        if (!explicitLanguage.isNullOrBlank()) {
            return normalize(explicitLanguage)
        }

        val principal = SecurityContextHolder.getContext().authentication?.principal
        if (principal is PermissionDecorator) {
            return normalize(principal.getPreferredLanguage())
        }

        return normalize(LocaleContextHolder.getLocale().language)
    }

    fun normalize(language: String?): String {
        val raw = language?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "en"
        return if (raw.startsWith("ar")) "ar" else "en"
    }
}
