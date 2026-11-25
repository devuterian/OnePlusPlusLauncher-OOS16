package com.wizpizz.onepluspluslauncher.hook.features

import android.util.Log
import android.view.KeyEvent
import android.view.WindowInsets
import com.highcapable.yukihookapi.hook.factory.method
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.highcapable.yukihookapi.hook.type.java.IntType
import com.wizpizz.onepluspluslauncher.hook.features.HookUtils.PREF_AUTO_FOCUS_SEARCH_SWIPE
import com.wizpizz.onepluspluslauncher.hook.features.HookUtils.TAG

/**
 * Auto-focuses search input when swiping up to enter All Apps state
 */
object SwipeUpAutoFocusHook {

    private const val OPLUS_ALL_APPS_CONTAINER_CLASS =
        "com.android.launcher3.allapps.OplusLauncherAllAppsContainerView"
    private const val EXTENDED_EDIT_TEXT_CLASS = "com.android.launcher3.ExtendedEditText"

    @Volatile
    private var lastSwipeFocusAt = 0L

    @Volatile
    private var searchImeWasVisible = false

    @Volatile
    private var lastImeVisible: Boolean? = null
    
    fun apply(packageParam: PackageParam) {
        packageParam.apply {
            hookScrollUpEnd()
            hookSearchBackKey()
            hookImeHiddenReset()
        }
    }

    // Search mode is entered only once the drawer has finished opening (onScrollUpEnd), the same
    // moment a tap on the search bar would. ColorOS 17 animates the search bar (alpha 0, scale 0.8)
    // and the app grid while the drawer opens; entering search mode on the first frame of that
    // animation (Launcher.onStateSetStart) raced it: the search bar stayed hidden, the app grid faded
    // out but kept taking touches, and the keyboard opened before the box could take focus.

    private fun PackageParam.hookScrollUpEnd() {
        OPLUS_ALL_APPS_CONTAINER_CLASS.toClassOrNull(appClassLoader)?.method {
            name = "onScrollUpEnd"
        }?.hook {
            after {
                if (!prefs.getBoolean(PREF_AUTO_FOCUS_SEARCH_SWIPE, true)) return@after
                if (HookUtils.isRedirectInProgress()) {
                    Log.d(TAG, "[AutoFocus] Skipping swipe focus - redirect in progress")
                    return@after
                }

                val now = System.currentTimeMillis()
                val classLoader = appClassLoader ?: return@after
                val view = instance as? android.view.View ?: return@after
                val launcher = HookUtils.getLauncherFromContext(view.context, classLoader) ?: return@after
                val searchModeActive = HookUtils.isSearchModeActive(launcher, classLoader)
                if (searchModeActive) {
                    // Already searching (e.g. returning to a drawer left in search mode): only make
                    // sure the box, not the drawer, owns the keyboard.
                    HookUtils.ensureSearchInputFocused(launcher, classLoader)
                    return@after
                }
                lastSwipeFocusAt = now
                HookUtils.drawerOpenTime = now
                Log.d(TAG, "[AutoFocus] Entering search mode via onScrollUpEnd")
                HookUtils.focusSearchInputOnce(launcher, classLoader)
            }
        } ?: Log.d(TAG, "[AutoFocus] onScrollUpEnd not found")
    }

    private fun PackageParam.hookSearchBackKey() {
        EXTENDED_EDIT_TEXT_CLASS.toClassOrNull(appClassLoader)?.method {
            name = "onKeyPreIme"
            param(IntType, KeyEvent::class.java)
        }?.hook {
            before {
                val keyCode = args.getOrNull(0) as? Int ?: return@before
                val event = args.getOrNull(1) as? KeyEvent ?: return@before
                if (keyCode != KeyEvent.KEYCODE_BACK || event.action != KeyEvent.ACTION_UP) return@before

                val editText = instance as? android.widget.EditText ?: return@before
                val classLoader = appClassLoader ?: return@before
                val launcher = HookUtils.getLauncherFromContext(editText.context, classLoader) ?: return@before
                if (HookUtils.resetSearchModeIfActive(launcher, classLoader)) {
                    Log.d(TAG, "[AutoFocus] Consumed back key and reset search mode")
                    result = true
                }
            }
        } ?: Log.d(TAG, "[AutoFocus] ExtendedEditText.onKeyPreIme not found")
    }

    private fun PackageParam.hookImeHiddenReset() {
        OPLUS_ALL_APPS_CONTAINER_CLASS.toClassOrNull(appClassLoader)?.method {
            name = "dispatchApplyWindowInsets"
            param(WindowInsets::class.java)
        }?.hook {
            after {
                val insets = args.getOrNull(0) as? WindowInsets ?: return@after
                // Insets are dispatched every frame while the keyboard animates; only act on changes.
                val imeVisible = insets.isVisible(WindowInsets.Type.ime())
                if (imeVisible == lastImeVisible) return@after

                val classLoader = appClassLoader ?: return@after
                val view = instance as? android.view.View ?: return@after
                val launcher = HookUtils.getLauncherFromContext(view.context, classLoader) ?: return@after
                val searchModeActive = HookUtils.isSearchModeActive(launcher, classLoader)

                if (!searchModeActive) {
                    lastImeVisible = imeVisible
                    searchImeWasVisible = false
                    return@after
                }

                if (imeVisible) {
                    lastImeVisible = true
                    searchImeWasVisible = true
                    return@after
                }

                // Leave lastImeVisible untouched here so the next insets pass re-checks.
                val justEnteredSearch = System.currentTimeMillis() - lastSwipeFocusAt < 700L
                if (justEnteredSearch) return@after
                lastImeVisible = false
                if (searchImeWasVisible) {
                    searchImeWasVisible = false
                    if (HookUtils.resetSearchModeIfActive(launcher, classLoader)) {
                        Log.d(TAG, "[AutoFocus] Reset search mode after IME hidden")
                    }
                }
            }
        } ?: Log.d(TAG, "[AutoFocus] dispatchApplyWindowInsets not found")
    }
}
