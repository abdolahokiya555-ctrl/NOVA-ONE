package com.novaone.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class NovaAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately passive in this starter build: no taps, typing, or navigation
        // occur without a separately designed, visible, user-confirmed command flow.
    }

    override fun onInterrupt() = Unit
}
