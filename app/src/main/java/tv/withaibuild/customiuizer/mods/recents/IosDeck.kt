package tv.withaibuild.customiuizer.mods.recents

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findClass
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findField
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findMethodExact
import tv.withaibuild.customiuizer.mods.utils.installHookGroup

/** MIUI 14 owns scrolling, pooling, cancellation and swipe actions. Only horizontal cards use Deck. */
internal class IosDeck(loader: ClassLoader) {
    private val horizontal = findClass("com.miui.home.recents.views.TaskStackViewsAlgorithmHorizontal", loader)
    private val transform = findClass("com.miui.home.recents.views.TaskViewTransform", loader)
    private val task = findClass("com.miui.home.recents.views.TaskView", loader)
    private val stack = findClass("com.miui.home.recents.views.TaskStackView", loader)
    private val touch = findClass("com.miui.home.recents.views.TaskStackViewTouchHandler", loader)
    private val props = findClass("com.android.systemui.shared.recents.utilities.AnimationProps", loader)
    private val immediate = props.getMethod("isImmediate")
    private val timing = findMethodExact(props, "apply", Int::class.javaPrimitiveType, ValueAnimator::class.java)
    private val stackView = findField(touch, "mTaskStackView")
    private val algorithm = findField(stack, "mLayoutAlgorithm")
    private val getStack = stack.getMethod("getStack")
    private val getTasks = getStack.returnType.getMethod("getStackTasks")
    private val getCards = stack.getMethod("getTaskViews")
    private val getTask = task.getMethod("getTask")
    private val ignored = findMethodExact(stack, "isIgnoredTask", getTask.returnType)
    private val hit = DeckHitTest()
    private val ignoreTranslation = task.getMethod("getIgnoreTranslationWhenFindTouchView")
    private val context = findField(horizontal, "mContext")
    private val window = findField(horizontal, "mWindowRect")
    private val insets = findField(horizontal, "mVisualRotationSystemInsets")
    private val gap = findField(horizontal, "mHorizontalGap")
    private val count = findField(horizontal, "mNumStackTasks")
    private val header = findField(horizontal, "mRecentsTaskViewHeaderHeight")
    private val bounds = findField(horizontal, "mTaskViewRectF")
    private val rect = findField(transform, "rect")
    private val scale = findField(transform, "scale")
    private val depth = findField(transform, "translationZ")
    private val visible = findField(transform, "visible")
    private val percent = if (MainModule.mPrefs.getBoolean("system_recents_ios18_deck_size_auto", true)) 0
        else MainModule.mPrefs.getInt("system_recents_ios18_deck_size", 75)

    // The launcher UI thread owns layout and touch. Do not retain a launcher or view.
    private var geometry: IosDeckGeometry? = null
    private var density = 0f

    fun install() {
        val position = findMethodExact(horizontal, "getTaskViewTransform", Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType, transform)
        check(position.declaringClass === horizontal) { "Deck: missing horizontal layout override" }
        val content = findMethodExact(horizontal.superclass, "getTaskViewWithoutHeaderRectF",
            Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        val apply = findMethodExact(transform, "applyToTaskView", task, ArrayList::class.java, props, Boolean::class.javaPrimitiveType)
        val pick = findMethodExact(touch, "findViewAtPoint", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        installHookGroup(listOf(
            apply to object : MethodHook() {
                override fun after(callback: AfterHookCallback) {
                    if (callback.getThrowable() != null) return
                    val frame = callback.getThisObject() ?: return
                    val z = depth.getFloat(frame)
                    if (z <= 0f || !visible.getBoolean(frame)) return
                    val view = callback.getArg(0) as View
                    val parent = view.parent
                    if (stack.isInstance(parent) && !horizontal.isInstance(algorithm.get(parent))) return
                    val value = scale.getFloat(frame)
                    if (view.translationZ != z) view.translationZ = z
                    if (view.scaleX == value && view.scaleY == value) return
                    // TaskViewTransform applies bounds only. Join the native animator list so that
                    // the host cancels scale and position together on interruption.
                    val animation = callback.getArg(2)
                    if (immediate.invoke(animation) == true) {
                        view.scaleX = value
                        view.scaleY = value
                    } else {
                        val zoom = ObjectAnimator.ofPropertyValuesHolder(view,
                            PropertyValuesHolder.ofFloat(View.SCALE_X, view.scaleX, value),
                            PropertyValuesHolder.ofFloat(View.SCALE_Y, view.scaleY, value))
                        timing.invoke(animation, 6, zoom)
                        @Suppress("UNCHECKED_CAST")
                        (callback.getArg(1) as ArrayList<Animator>).add(zoom)
                    }
                }
            },
            pick to object : MethodHook() {
                override fun before(callback: BeforeHookCallback) {
                    val host = stackView.get(callback.getThisObject()) ?: return
                    if (!horizontal.isInstance(algorithm.get(host))) return
                    val cards = getCards.invoke(host) as List<*>
                    val tasks = getTasks.invoke(getStack.invoke(host)) as List<*>
                    val x = callback.getArg(0) as Float
                    val y = callback.getArg(1) as Float
                    var front: View? = null
                    var hasDeck = false
                    for (index in cards.indices) {
                        val card = cards[index] as? View ?: continue
                        if (card.visibility != View.VISIBLE || card.translationZ <= 0f) continue
                        hasDeck = true
                        if (front != null && card.z <= front.z) continue
                        if (card.alpha <= .01f || !card.hasOnClickListeners()) continue
                        if (!hit.contains(card, x, y, ignoreTranslation.invoke(card) == true)) continue
                        // As in getChildViewForTask, a pooled view must still own this exact task.
                        val bound = getTask.invoke(card) ?: continue
                        if (tasks.indices.none { tasks[it] === bound } || ignored.invoke(host, bound) == true) continue
                        front = card
                    }
                    if (hasDeck) callback.returnAndSkip(front)
                }
            },
            content to object : MethodHook() {
                override fun after(callback: AfterHookCallback) {
                    if (callback.getThrowable() != null || !horizontal.isInstance(callback.getThisObject())) return
                    val area = callback.getResult() as? RectF ?: return
                    layout(callback, area, null)
                }
            },
            position to object : MethodHook() {
                override fun after(callback: AfterHookCallback) {
                    if (callback.getThrowable() != null) return
                    val frame = callback.getArg(2) ?: return
                    layout(callback, rect.get(frame) as RectF, frame)
                }
            },
        ))
    }

    private fun layout(callback: AfterHookCallback, area: RectF, frame: Any?) {
        val owner = callback.getThisObject()
        val index = callback.getArg(0) as Int
        val scroll = callback.getArg(1) as Float
        val size = count.getInt(owner)
        val card = bounds.get(owner) as RectF
        val screen = window.get(owner) as Rect
        val safe = insets.get(owner) as Rect
        val width = (screen.width() - safe.left - safe.right).toFloat()
        val height = (screen.height() - safe.top - safe.bottom).toFloat()
        val step = card.width() + gap.getFloat(owner)
        if (index !in 0 until size || !scroll.isFinite() || card.isEmpty || width <= 0f || height <= 0f || step <= 0f) return
        val dp = (context.get(owner) as Context).resources.displayMetrics.density
        val ratio = DeckViewport.pageScale(width, height, card.width(), card.height(), percent)
        var model = geometry
        if (model == null || model.width != width || model.baseWidth != card.width() || model.pageScale != ratio || dp != density) {
            model = IosDeckGeometry(width, card.width(), dp, ratio)
            geometry = model
            density = dp
        }
        val cursor = -scroll * card.width() / step
        val presentation = model.presentationCursor(index, cursor)
        val zoom = model.scale(index, presentation)
        if (frame == null) {
            // getTaskViewWithoutHeaderRectF calls the transform above and then adds the unscaled header.
            val headerHeight = header.getInt(owner).toFloat()
            area.top -= headerHeight
            model.content(area, zoom, headerHeight)
            return
        }
        val left = model.left(index, presentation, (screen.left + safe.left).toFloat(), zoom)
        val top = DeckViewport.top(area.top, (screen.top + safe.top).toFloat(), height, card.height(), screen.width() > screen.height())
        val shown = model.candidate(index, size, cursor) &&
            left + card.width() * (1f + zoom) * .5f > screen.left - width * .25f &&
            left + card.width() * (1f - zoom) * .5f < screen.right + width * .25f
        area.offsetTo(left, top)
        scale.setFloat(frame, zoom)
        depth.setFloat(frame, 1f / (index + 1))
        visible.setBoolean(frame, shown)
    }

    companion object {
        @JvmStatic
        fun install(loader: ClassLoader) {
            ModuleHelper.guarded("Deck") { IosDeck(loader).install() }
        }
    }
}
