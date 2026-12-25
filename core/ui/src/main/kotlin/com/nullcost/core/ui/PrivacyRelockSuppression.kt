package com.nullcost.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * One-shot callback invoked immediately before launching an external Android system picker
 * (SAF tree/document picker, CreateDocument, OpenDocument, Photo Picker) so returning from
 * the picker within the configured grace window does not trigger a false privacy relock.
 */
val LocalSuppressNextPrivacyRelock = staticCompositionLocalOf<() -> Unit> { {} }
