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
    private const val TRANSITION_CONTROLLER_CLASS =
        "com.android.launcher3.allapps.OplusAllAppsTransitionController"
    private const val BASE_TRANSITION_CONTROLLER_CLASS =
        "com.android.launcher3.allapps.AllAppsTransitionController"

    @Volatile
    private var lastSwipeFocusAt = 0L

    @Volatile
    private var searchImeWasVisible = false

    @Volatile
    private var lastImeVisible: Boolean? = null
    
    @Volatile
    private var searchPagePrepared = false

    fun apply(packageParam: PackageParam) {
        packageParam.apply {
            hookOpenAnimationBuild()
            hookScrollUpEnd()
            hookSearchBackKey()
            hookImeHiddenReset()
        }
    }

    // The search page is switched on before the opening animation is built, and the keyboard comes
    // up once the drawer has finished opening (onScrollUpEnd). Entering search mode on the first
    // frame of the animation (Launcher.onStateSetStart, the old way) came after the launcher had
    // already queued its grid fade-in, so the two fought: the search bar stayed hidden, the grid
    // faded out but kept taking touches, and the keyboard opened before the box could take focus.

    private fun PackageParam.hookOpenAnimationBuild() {
        // Look members up by exact name and signature only. Listing all declared methods or fields
        // of the controller resolves every referenced type, and one of them (xi.l on 17.3.12) cannot
        // be loaded: the NoClassDefFoundError killed the launcher on every start.
        val targets = try {
            val cl = appClassLoader ?: return
            val controllerClass = Class.forName(TRANSITION_CONTROLLER_CLASS, false, cl)
            val baseClass = Class.forName(BASE_TRANSITION_CONTROLLER_CLASS, false, cl)
            val stateClass = Class.forName(HookUtils.LAUNCHER_STATE_CLASS, false, cl)
            val build = controllerClass.getDeclaredMethod(
                "setStateWithAnimation", stateClass,
                Class.forName("com.android.launcher3.states.StateAnimationConfig", false, cl),
                Class.forName("com.android.launcher3.anim.PendingAnimation", false, cl),
            )
            val progressGetter = baseClass.getDeclaredMethod("getProgress").apply { isAccessible = true }
            val launcherField = baseClass.getDeclaredField("mLauncher").apply { isAccessible = true }
            // Do not read LauncherState.ALL_APPS here: that runs LauncherState's static init before
            // the launcher Application exists, and a class it pulls in (xi.l) fails for good.
            val allAppsField = stateClass.getField("ALL_APPS")
            OpenTargets(build, progressGetter, launcherField, allAppsField)
        } catch (e: Throwable) {
            Log.d(TAG, "[AutoFocus] drawer open hook unavailable: $e")
            return
        }
        val (build, progressGetter, launcherField, allAppsField) = targets

        // Every drawer frame: let a prepared search list close its last gap together with the drawer.
        try {
            Class.forName(TRANSITION_CONTROLLER_CLASS, false, appClassLoader)
                .getDeclaredMethod("setProgress", Float::class.javaPrimitiveType).hook {
                    after {
                        try {
                            if (HookUtils.followDrawerProgress(args.getOrNull(0) as? Float ?: return@after)) {
                                // Drawer let go halfway and fell back closed: forget the prepared page.
                                searchPagePrepared = false
                            }
                        } catch (_: Throwable) {
                        }
                    }
                }
        } catch (e: Throwable) {
            Log.d(TAG, "[AutoFocus] setProgress hook unavailable: $e")
        }

        build.hook {
            before {
                try {
                    // Called only while the launcher runs, so LauncherState is already initialised.
                    if (args.getOrNull(0) !== allAppsField.get(null)) return@before
                    if (!prefs.getBoolean(PREF_AUTO_FOCUS_SEARCH_SWIPE, true)) return@before
                    if (HookUtils.isRedirectInProgress()) return@before
                    // Only when opening from home (drawer fully closed), not when returning to it.
                    val progress = progressGetter.invoke(instance) as? Float ?: return@before
                    if (progress < 0.999f) return@before
                    val classLoader = appClassLoader ?: return@before
                    val launcher = launcherField.get(instance) ?: return@before
                    if (HookUtils.prepareSearchPageBeforeOpen(launcher, classLoader)) {
                        searchPagePrepared = true
                        lastSwipeFocusAt = System.currentTimeMillis()
                    }
                } catch (e: Throwable) {
                    Log.d(TAG, "[AutoFocus] search page prepare skipped: $e")
                }
            }
        }
    }

    private data class OpenTargets(
        val build: java.lang.reflect.Method,
        val progressGetter: java.lang.reflect.Method,
        val launcherField: java.lang.reflect.Field,
        val allAppsField: java.lang.reflect.Field,
    )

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
                val prepared = searchPagePrepared
                searchPagePrepared = false
                if (searchModeActive) {
                    lastSwipeFocusAt = now
                    if (prepared) {
                        Log.d(TAG, "[AutoFocus] Drawer opened on the search page, showing keyboard")
                        HookUtils.openKeyboardOnPreparedSearch(launcher, classLoader)
                    } else {
                        // Already searching (e.g. returning to a drawer left in search mode): only
                        // make sure the box, not the drawer, owns the keyboard.
                        HookUtils.ensureSearchInputFocused(launcher, classLoader)
                    }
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
