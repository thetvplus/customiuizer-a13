package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

@Suppress("UNUSED_PARAMETER", "DEPRECATION")
object LauncherIconHooks {

    private const val RENAME_PREFIX = "pref_key_launcher_renameapps_list:"

    @JvmStatic
    fun RenameShortcutsHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val info = XposedHelpers.findClassIfExists("com.miui.home.launcher.ShortcutInfo", loader) ?: return
        val item = XposedHelpers.findClassIfExists("com.miui.home.launcher.ItemInfo", loader) ?: return
        val isApp = XposedHelpers.findMethodExactIfExists(item, "isApplicatoin") ?: return
        val component = XposedHelpers.findMethodExactIfExists(info, "getComponentName") ?: return
        val userField = XposedHelpers.findFieldIfExists(info, "user") ?: return
        val title = XposedHelpers.findMethodExactIfExists(info, "getTitle", Context::class.java) ?: return
        if (!title.returnType.isAssignableFrom(String::class.java)) return

        fun renameKey(shortcut: Any): String? {
            if (isApp.invoke(shortcut) != true) return null
            val name = component.invoke(shortcut) as? ComponentName ?: return null
            val user = userField.get(shortcut) as? UserHandle ?: return null
            return "$RENAME_PREFIX${name.packageName}|${name.className}|${user.hashCode()}"
        }

        // mLabel is persisted by onAddToDatabase. getTitle(null) supplies the shortcut's identity.
        ModuleHelper.hookMethod(title, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.getArg(0) == null || param.result == null) return
                val key = renameKey(param.thisObject) ?: return
                val alias = MainModule.mPrefs.getString(key, "")
                if (alias.isNotEmpty()) param.result = alias
            }
        }) ?: return

        val launcher = XposedHelpers.findClassIfExists("com.miui.home.launcher.Launcher", loader) ?: return
        val loaded = XposedHelpers.findFieldIfExists(launcher, "mAllLoadedShortcut")
            ?: XposedHelpers.findFieldIfExists(launcher, "mAllLoadedApps")
            ?: XposedHelpers.findFieldIfExists(launcher, "mLoadedAppsAndShortcut") ?: return
        val refresh = XposedHelpers.findMethodExactIfExists(info, "updateBuddyIconView", launcher)
        ModuleHelper.findAndHookMethod(launcher, "onCreate", android.os.Bundle::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                ModuleHelper.observeOwnedPreferenceChange("launcher.renameShortcuts", param.thisObject) { owner, key ->
                    if (key == null || !key.startsWith(RENAME_PREFIX)) return@observeOwnedPreferenceChange
                    val act = owner as? Activity ?: return@observeOwnedPreferenceChange
                    act.runOnUiThread {
                        if (act.isDestroyed || act.isFinishing) return@runOnUiThread
                        try {
                            val mAllLoadedApps = loaded.get(act) as? Collection<*> ?: return@runOnUiThread
                            for (shortcut in mAllLoadedApps) {
                                if (shortcut == null || !info.isInstance(shortcut) || renameKey(shortcut) != key) continue
                                if (refresh != null) {
                                    refresh.invoke(shortcut, act)
                                } else {
                                    val icon = XposedHelpers.callMethod(shortcut, "getBuddyIconView")
                                    if (icon != null) XposedHelpers.callMethod(icon, "updateInfo", act, shortcut)
                                }
                                break
                            }
                        } catch (t: Throwable) {
                            RuntimeFatality.throwIfFatal(t)
                            XposedHelpers.log(t)
                        }
                    }
                }
            }
        })
    }

    @JvmStatic
    fun TitleShadowHook(lpparam: PackageReadyParam) {
        val utils = XposedHelpers.findClassIfExists("com.miui.home.launcher.WallpaperUtils", lpparam.classLoader) ?: return
        val colorMethod = XposedHelpers.findMethodExactIfExists(utils, "getIconTitleShadowColor")
            ?: XposedHelpers.findMethodExactIfExists(utils, "getTitleShadowColor", Integer.TYPE) ?: return
        if (colorMethod.returnType != Integer.TYPE) return
        ModuleHelper.hookMethod(colorMethod, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val color = param.result as? Int ?: return
                if (color == Color.TRANSPARENT) return
                val alpha = Color.alpha(color)
                param.result = Color.argb(Math.round(alpha + (255 - alpha) / 1.9f), Color.red(color), Color.green(color), Color.blue(color))
            }
        })
    }

    @JvmStatic
    fun IconScaleHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.ShortcutIcon", lpparam.classLoader, "restoreToInitState", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mIconContainer = XposedHelpers.getObjectField(param.getThisObject(), "mIconContainer") as? ViewGroup ?: return
                if (mIconContainer.getChildAt(0) == null) return
                val multx = Math.sqrt(MainModule.mPrefs.getInt("launcher_iconscale", 100) / 100.0).toFloat()
                mIconContainer.getChildAt(0).scaleX = multx
                mIconContainer.getChildAt(0).scaleY = multx
            }
        })

        ModuleHelper.findAndHookMethod("com.miui.home.launcher.ItemIcon", lpparam.classLoader, "onFinishInflate", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val multx = Math.sqrt(MainModule.mPrefs.getInt("launcher_iconscale", 100) / 100.0).toFloat()

                val mIconContainer = XposedHelpers.getObjectField(param.getThisObject(), "mIconContainer") as? ViewGroup
                if (mIconContainer != null && mIconContainer.getChildAt(0) != null) {
                    mIconContainer.getChildAt(0).scaleX = multx
                    mIconContainer.getChildAt(0).scaleY = multx
                    mIconContainer.clipToPadding = false
                    mIconContainer.clipChildren = false
                }

                if (multx > 1) {
                    val mMessage = XposedHelpers.getObjectField(param.getThisObject(), "mMessage") as? TextView
                    if (mMessage != null)
                        mMessage.addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
                            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
                            override fun afterTextChanged(s: Editable) {
                                ModuleHelper.guarded("LauncherIconHooks.messageTextWatcher") {
                                    val maxWidth = mMessage.resources.getDimensionPixelSize(mMessage.resources.getIdentifier("icon_message_max_width", "dimen", lpparam.packageName))
                                    mMessage.measure(View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST))
                                    mMessage.translationX = -mMessage.measuredWidth * (multx - 1) / 2f
                                    mMessage.translationY = mMessage.measuredHeight * (multx - 1) / 2f
                                }
                            }
                        })
                }

                XposedHelpers.setAdditionalInstanceField(param.getThisObject(), "mMessageAnimationOrig", XposedHelpers.getObjectField(param.getThisObject(), "mMessageAnimation"))
                XposedHelpers.setObjectField(param.getThisObject(), "mMessageAnimation", Runnable {
                    try {
                        val mMessageAnimationOrig = XposedHelpers.getAdditionalInstanceField(param.getThisObject(), "mMessageAnimationOrig") as? Runnable
                        mMessageAnimationOrig?.run()
                        val mIsShowMessageAnimation = XposedHelpers.getBooleanField(param.getThisObject(), "mIsShowMessageAnimation")
                        if (mIsShowMessageAnimation) {
                            val mMessage = XposedHelpers.getObjectField(param.getThisObject(), "mMessage") as? View
                            mMessage?.animate()?.cancel()
                            mMessage?.animate()?.scaleX(multx)?.scaleY(multx)?.setStartDelay(0)?.start()
                        }
                    } catch (t: Throwable) {
                        RuntimeFatality.throwIfFatal(t)
                        XposedHelpers.log(t)
                    }
                })
            }
        })

        ModuleHelper.findAndHookMethod("com.miui.home.launcher.ItemIcon", lpparam.classLoader, "getIconLocation", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val multx = Math.sqrt(MainModule.mPrefs.getInt("launcher_iconscale", 100) / 100.0).toFloat()
                val rect = param.getResult() as? android.graphics.Rect ?: return
                rect.right = rect.left + Math.round(rect.width() * multx)
                rect.bottom = rect.top + Math.round(rect.height() * multx)
                param.setResult(rect)
            }
        })

        @Suppress("ResultOfMethodCallIgnored")
        ModuleHelper.findAndHookMethodSilently("com.miui.home.launcher.gadget.ClearButton", lpparam.classLoader, "onCreate", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mIconContainer = XposedHelpers.getObjectField(param.getThisObject(), "mIconContainer") as? ViewGroup ?: return
                if (mIconContainer.getChildAt(0) == null) return
                val multx = Math.sqrt(MainModule.mPrefs.getInt("launcher_iconscale", 100) / 100.0).toFloat()
                mIconContainer.getChildAt(0).scaleX = multx
                mIconContainer.getChildAt(0).scaleY = multx
            }
        })
    }

    @JvmStatic
    fun TitleFontSizeHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val pkg = lpparam.packageName
        val item = XposedHelpers.findClassIfExists("com.miui.home.launcher.ItemIcon", loader) ?: return
        val titleField = XposedHelpers.findFieldIfExists(item, "mTitle") ?: return
        if (!TextView::class.java.isAssignableFrom(titleField.type)) return

        fun resize(title: TextView) {
            val sp = MainModule.mPrefs.getInt("launcher_titlefontsize", 5)
            if (sp <= 5) return
            val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), title.resources.displayMetrics)
            if (title.textSize != px) title.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        }
        val applyTitle = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                // The factories are static and can return an existing icon for this parent.
                val icon = param.result ?: param.thisObject ?: return
                if (item.isInstance(icon)) (titleField.get(icon) as? TextView)?.let(::resize)
            }
        }
        ModuleHelper.findAndHookMethod(item, "onFinishInflate", applyTitle)
        if (pkg == "com.mi.android.globallauncher") {
            ModuleHelper.hookAllMethodsSilently(item, "setTitleColorMode", applyTitle)
        }
        val shortcut = "com.miui.home.launcher.ShortcutIcon"
        val launcher = "com.miui.home.launcher.Launcher"
        val info = "com.miui.home.launcher.ShortcutInfo"
        // The three-argument overload delegates to this implementation on both A13 launchers.
        if (!ModuleHelper.findAndHookMethodSilently(shortcut, loader, "fromXml",
                Integer.TYPE, launcher, ViewGroup::class.java, info, applyTitle)) {
            ModuleHelper.findAndHookMethodSilently(shortcut, loader, "fromXml", launcher, ViewGroup::class.java, info, applyTitle)
        }
        ModuleHelper.findAndHookMethodSilently(shortcut, loader, "createShortcutIcon",
            Integer.TYPE, launcher, ViewGroup::class.java, applyTitle)

        ModuleHelper.findAndHookMethodSilently("com.miui.home.launcher.common.Utilities", loader,
            "adaptTitleStyleToWallpaper", Context::class.java, TextView::class.java, Integer.TYPE, Integer.TYPE,
            object : MethodHook() {
                private var titleId = -1

                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null) return
                    val title = param.getArg(1) as? TextView ?: return
                    if (titleId == -1) titleId = title.resources.getIdentifier("icon_title", "id", pkg)
                    if (titleId != 0 && title.id == titleId) resize(title)
                }
            })
    }

    @JvmStatic
    fun TitleTopMarginHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.ItemIcon", lpparam.classLoader, "onFinishInflate", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mTitleContainer = XposedHelpers.getObjectField(param.getThisObject(), "mTitleContainer") as? ViewGroup ?: return
                val lp = mTitleContainer.layoutParams
                val opt = Math.round((MainModule.mPrefs.getInt("launcher_titletopmargin", 0) - 11) * mTitleContainer.resources.displayMetrics.density)
                if (lp is RelativeLayout.LayoutParams) {
                    lp.topMargin = opt
                    mTitleContainer.layoutParams = lp
                } else {
                    mTitleContainer.translationY = opt.toFloat()
                    mTitleContainer.clipChildren = false
                    mTitleContainer.clipToPadding = false
                    (mTitleContainer.parent as? ViewGroup)?.clipChildren = false
                    (mTitleContainer.parent as? ViewGroup)?.clipToPadding = false
                }
            }
        })
    }

    @JvmStatic
    fun HideTitlesHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.ItemIcon", lpparam.classLoader, "onFinishInflate", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mTitleContainer = XposedHelpers.getObjectField(param.getThisObject(), "mTitleContainer") as? View
                if (mTitleContainer != null) mTitleContainer.visibility = View.GONE
            }
        })
    }
}
