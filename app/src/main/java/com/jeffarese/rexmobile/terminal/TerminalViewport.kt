package com.jeffarese.rexmobile.terminal

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import com.jeffarese.rexmobile.terminal.emulator.Keys
import com.jeffarese.rexmobile.terminal.emulator.TerminalSession
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.view.TerminalRenderer
import com.jeffarese.rexmobile.terminal.view.TerminalView
import com.jeffarese.rexmobile.terminal.view.TerminalViewClient
import com.jeffarese.rexmobile.ui.StickyModifiers
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

internal enum class TerminalDragAxis { UNDECIDED, HORIZONTAL, VERTICAL }

internal fun terminalDragAxis(axis: TerminalDragAxis, dx: Float, dy: Float, slop: Float): TerminalDragAxis = when {
    axis != TerminalDragAxis.UNDECIDED -> axis
    dx * dx + dy * dy <= slop * slop -> TerminalDragAxis.UNDECIDED
    abs(dx) > abs(dy) -> TerminalDragAxis.HORIZONTAL
    else -> TerminalDragAxis.VERTICAL
}

internal data class TerminalGrid(
    val typeface: Typeface,
    val boldTypeface: Typeface?,
    val textSize: Int,
    val cellWidth: Float,
    val rowHeight: Float,
    val firstRowTop: Float,
    val sidePadding: Int,
    val mirrorColumns: Int?,
) {
    val baseline: Float get() = rowHeight - firstRowTop
}

/**
 * Hosts a [TerminalView] and decides how big its text is.
 *
 * - Mirror: the remote terminal keeps its size, the whole grid is fitted on screen, and two fingers
 *   zoom and pan it. One finger still scrolls history and selects text.
 * - Phone: the remote terminal is resized to this screen, and pinching changes the font size.
 */
@SuppressLint("ViewConstructor")
class TerminalViewport(context: Context, private val typeface: Typeface, private val boldTypeface: Typeface? = null) : FrameLayout(context) {
    enum class Mode { MIRROR, PHONE }

    val terminalView = TerminalView(context, null)
    private val client = ViewClient()

    var mode = Mode.MIRROR
        set(value) {
            if (field == value) return
            field = value
            resetZoom()
            relayout()
        }

    /** The remote grid, used in mirror mode. */
    var remoteSize: RemoteSize? = null
        set(value) {
            if (field == value) return
            field = value
            relayout()
        }

    /** Font size in phone mode, in pixels. */
    var phoneTextSize: Int = sp(DEFAULT_TEXT_SP)
        set(value) {
            val v = value.coerceIn(minText, maxText)
            if (field == v) return
            field = v
            relayout()
        }

    var onPhoneTextSizeChanged: (Int) -> Unit = {}
    var onTap: () -> Unit = {}
    internal var onPaneDragStart: (() -> Boolean)? = null
    internal var onPaneDrag: (distance: Float) -> Unit = {}
    internal var onPaneDragEnd: (velocity: Float, cancelled: Boolean) -> Unit = { _, _ -> }
    internal var onBottomPull: ((distanceDp: Float) -> Unit)? = null
    internal var canPullAtBottom: (programScroll: Boolean) -> Boolean = { false }
    internal var onBottomPullEnd: (cancelled: Boolean) -> Unit = {}

    internal fun previewGrid(size: RemoteSize?): TerminalGrid {
        val mirrorSize = size?.takeIf { mode == Mode.MIRROR && width > 0 && height > 0 }
        val fit = mirrorSize?.let { fitMirror(it, width - paddingLeft - paddingRight, height) }
        val text = fit?.textSize ?: phoneTextSize
        val metrics = fit?.metrics ?: TerminalRenderer.measureFont(text, typeface)
        return TerminalGrid(typeface, boldTypeface, text, metrics.cellWidth, metrics.lineSpacing.toFloat(),
            metrics.firstRowTop.toFloat(), paddingLeft, mirrorSize?.columns)
    }

    internal fun imePaneOffset(visibleHeight: Int, paneWidth: Int, paneHeight: Int): Int {
        val size = remoteSize
        if (mode != Mode.MIRROR || size == null || zoom > 1.001f) return visibleHeight - paneHeight
        // A width-limited mirror grid can leave a lot of space under its last row. Let
        // the keyboard cross that space before moving the grid out of its usual top alignment.
        val fit = fitMirror(size, paneWidth - paddingLeft - paddingRight, paneHeight)
        val gridHeight = size.rows * fit.metrics.lineSpacing + fit.metrics.firstRowTop
        return minOf(0, visibleHeight - minOf(gridHeight, paneHeight))
    }

    internal fun phoneGridSize(grid: TerminalGrid): RemoteSize? = if (width <= 0 || height <= 0) null else RemoteSize(
        ((width - paddingLeft - paddingRight) / grid.cellWidth).toInt().coerceAtLeast(4),
        ((height - grid.firstRowTop) / grid.rowHeight).toInt().coerceAtLeast(4),
    )

    private var afterDraw: (() -> Unit)? = null
    private var capturing = false
    private var frameBeforeCover: Bitmap? = null

    internal fun freezeFrame(): Bitmap? {
        if (width <= 0 || height <= 0 || terminalView.currentSession?.emulator == null) return null
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            capturing = true
            try { draw(Canvas(it)) } finally { capturing = false }
        }
    }

    // Stream callbacks can replace the grid before Compose has put its cover on screen.
    internal fun holdUntilCovered(frame: Bitmap?) {
        frameBeforeCover = frame
    }

    internal fun coverApplied() {
        if (frameBeforeCover == null) return
        frameBeforeCover = null
        invalidate()
    }

    /** Wait for a ready draw followed by a frame with no new terminal output. */
    internal fun afterTerminalDraw(session: TerminalSession, revision: () -> Long?, callback: () -> Unit): () -> Unit {
        var active = true
        var previous: Long? = null
        fun drawable() = if (terminalView.currentSession === session && session.emulator != null &&
            !isLayoutRequested && !terminalView.isLayoutRequested) revision() else null
        lateinit var listener: () -> Unit
        listener = {
            val frame = drawable()
            if (frame != null && previous == frame) {
                afterDraw = null
                post {
                    if (active && drawable() == frame) callback()
                    else if (active && afterDraw == null) {
                        previous = null
                        afterDraw = listener
                        invalidate()
                    }
                }
            } else {
                previous = frame
                if (frame != null) postInvalidateOnAnimation()
            }
        }
        afterDraw = listener
        invalidate()
        return {
            active = false
            if (afterDraw === listener) afterDraw = null
        }
    }

    internal val terminalBackground: Int
        get() {
            val emulator = terminalView.currentSession?.emulator
            val palette = emulator?.mColors?.mCurrentColors ?: RemoteTerminal.themeColors ?: RemoteTerminal.DEFAULT_COLORS
            return palette[if (emulator?.isReverseVideo == true) TextStyle.COLOR_INDEX_FOREGROUND else TextStyle.COLOR_INDEX_BACKGROUND]
        }

    private val backgroundPaint = Paint()

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        // A pending switch or a palette change needs the parent layer to draw as well.
        if (afterDraw != null || backgroundPaint.color != terminalBackground) invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        frameBeforeCover?.let {
            canvas.drawBitmap(it, 0f, 0f, null)
            return
        }
        backgroundPaint.color = terminalBackground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        // Until there is an emulator, the child would paint black over the theme.
        if (terminalView.currentSession?.emulator != null) {
            super.dispatchDraw(canvas)
            if (!capturing) afterDraw?.invoke()
        }
    }

    /** Called for each key or character typed into the terminal, from a keyboard of either kind. */
    var onTyped: () -> Unit = {}

    /** Called on the main thread when the view scrolls into history: rows above the live screen, 0 at the bottom. */
    var onScrollbackChanged: (rows: Int) -> Unit = {}

    /**
     * When set, Esc from a hardware keyboard goes here as a key event instead of as a byte, with the
     * modifiers held and the sticky ones from the key bar. A lone Esc byte could run into the next
     * bytes typed and reach the program as Alt plus that key.
     */
    var onRemoteKey: ((RemoteKey) -> Unit)? = null

    /** Rows scrolled up into history, 0 at the live bottom. */
    val scrollbackRows: Int get() = terminalView.scrollbackRows

    /** Glide back to the live screen, stopping any fling. */
    fun scrollToBottom() = terminalView.scrollToBottom()

    /** Share the key bar's modifiers so locked keys stay held when the keyboard consumes a key. */
    internal val modifiers = StickyModifiers()
    var stickyShift: Boolean
        get() = modifiers.shift
        set(value) { modifiers.shift = value }
    var stickyCtrl: Boolean
        get() = modifiers.ctrl
        set(value) { modifiers.ctrl = value }
    var stickyAlt: Boolean
        get() = modifiers.alt
        set(value) { modifiers.alt = value }
    var onModifiersConsumed: () -> Unit = {}

    private val minText = sp(MIN_TEXT_SP)
    private val maxText = sp(MAX_TEXT_SP)
    private var appliedTextSize = -1

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics).toInt()

    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var pinchStartText = 0
    /** How far the fingers have spread since the pinch began, within what keeps the text size in bounds. */
    private var pinchScale = 1f

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            terminalView.stopScrolling()
            pinchStartText = phoneTextSize
            pinchScale = 1f
            if (zoom == 1f) {
                panX = terminalView.left.toFloat()
                panY = terminalView.top.toFloat()
            }
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (mode == Mode.PHONE) {
                // Each event's factor is a step from the last one: rounded one at a time, a slow pinch would never grow the text.
                val start = pinchStartText.toFloat()
                pinchScale = (pinchScale * detector.scaleFactor).coerceIn(minText / start, maxText / start)
                phoneTextSize = (start * pinchScale).roundToInt()
                return true
            }
            val newZoom = (zoom * detector.scaleFactor).coerceIn(1f, 6f)
            val f = newZoom / zoom
            // Keep the point under the fingers still while zooming, and follow the fingers.
            panX = detector.focusX - (detector.focusX - panX) * f + (detector.focusX - lastFocusX)
            panY = detector.focusY - (detector.focusY - panY) * f + (detector.focusY - lastFocusY)
            zoom = newZoom
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            applyTransform()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            if (mode == Mode.PHONE && phoneTextSize != pinchStartText) onPhoneTextSizeChanged(phoneTextSize)
        }
    })

    init {
        // A little room at the sides, so text doesn't run into the screen's edges. It shows this view's
        // background, the terminal's own default one, and phone mode fits its columns inside it.
        val side = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, SIDE_PADDING_DP, resources.displayMetrics).toInt()
        setPadding(side, 0, side, 0)
        // A zoomed grid still reaches the edges.
        clipToPadding = false
        clipChildren = true
        terminalView.setTerminalViewClient(client)
        terminalView.setTextSize(phoneTextSize)
        terminalView.setTypeface(typeface, boldTypeface)
        terminalView.isFocusable = true
        terminalView.isFocusableInTouchMode = true
        addView(terminalView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun attach(session: TerminalSession) {
        // A zoom into one terminal means nothing for another.
        if (terminalView.currentSession !== session) resetZoom()
        terminalView.attachSession(session)
        invalidate()
        appliedTextSize = -1
        relayout()
        terminalView.onScreenUpdated()
    }

    internal fun detach() {
        frameBeforeCover = null
        terminalView.attachSession(null)
        invalidate()
    }

    fun resetZoom() {
        zoom = 1f
        applyTransform()
    }

    fun showKeyboard() {
        terminalView.requestFocus()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(terminalView, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
        terminalView.clearFocus()
    }

    /** Send a special key, encoded for the modes the program has turned on. */
    fun sendKey(keyCode: Int, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) {
        if (terminalView.currentSession?.emulator != null) terminalView.handleKeyCode(keyCode, Keys.mods(ctrl, alt, shift))
    }

    /**
     * The bytes for [text], one character typed with ctrl or alt held, encoded as a key press for the modes the
     * program has turned on. Null without a terminal, or for longer text.
     */
    fun encodeTyped(text: String, ctrl: Boolean, alt: Boolean, shift: Boolean): ByteArray? {
        val emulator = terminalView.currentSession?.emulator ?: return null
        if (text.isEmpty() || Character.charCount(text.codePointAt(0)) != text.length) return null
        val mods = Keys.mods(ctrl, alt, shift)
        return when (val cp = text.codePointAt(0)) {
            '\n'.code, '\r'.code -> emulator.encodeKey(KeyEvent.KEYCODE_ENTER, mods)
            '\t'.code -> emulator.encodeKey(KeyEvent.KEYCODE_TAB, mods)
            else -> emulator.encodeCodePoint(cp, mods)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { relayout() }
    }

    private fun relayout() {
        // Not laid out yet: the terminal's first layout should already measure the saved text size.
        if (width == 0 || height == 0) return setText(phoneTextSize)
        when (mode) {
            Mode.PHONE -> {
                setText(phoneTextSize)
                setTerminalSize(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            Mode.MIRROR -> {
                val size = remoteSize
                if (size == null) {
                    setText(phoneTextSize)
                    setTerminalSize(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    return
                }
                val fit = fitMirror(size, width - paddingLeft - paddingRight, height)
                setText(fit.textSize)
                val w = ceil(size.columns * terminalView.fontWidth).toInt() + 2
                val h = size.rows * terminalView.fontLineSpacing + terminalView.fontLineSpacingAndAscent + 2
                setTerminalSize(w, h)
            }
        }
        applyTransform()
    }

    private fun setText(px: Int) {
        if (px == appliedTextSize) return
        appliedTextSize = px
        terminalView.setTextSize(px)
    }

    private fun setTerminalSize(w: Int, h: Int) {
        val lp = terminalView.layoutParams as LayoutParams
        if (lp.width == w && lp.height == h) return
        lp.width = w
        lp.height = h
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        terminalView.layoutParams = lp
    }

    private data class MirrorFit(
        val size: RemoteSize, val width: Int, val height: Int, val maxText: Int,
        val textSize: Int, val metrics: TerminalRenderer.FontMetrics,
    )

    private var lastMirrorFit: MirrorFit? = null

    /** The largest text size, up to the phone size plus 2sp, that fits the whole grid on screen. */
    private fun fitMirror(size: RemoteSize, width: Int, height: Int): MirrorFit {
        var lo = minText
        val maxText = max(minText, phoneTextSize + sp(2f))
        lastMirrorFit?.let {
            if (it.size == size && it.width == width && it.height == height && it.maxText == maxText) return it
        }
        var hi = maxText
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            val metrics = TerminalRenderer.measureFont(mid, typeface)
            if (size.columns * metrics.cellWidth <= width &&
                size.rows * metrics.lineSpacing + metrics.firstRowTop <= height
            ) lo = mid
            else hi = mid - 1
        }
        return MirrorFit(size, width, height, maxText, lo, TerminalRenderer.measureFont(lo, typeface))
            .also { lastMirrorFit = it }
    }

    /** Place the grid: `panX`/`panY` are its visible top-left corner in this view. */
    private fun applyTransform() {
        val tv = terminalView
        if (mode == Mode.PHONE || zoom <= 1.001f) {
            zoom = 1f
            panX = tv.left.toFloat()
            panY = tv.top.toFloat()
        } else {
            val contentW = tv.width * zoom
            val contentH = tv.height * zoom
            panX = if (contentW <= width) (width - contentW) / 2 else panX.coerceIn(width - contentW, 0f)
            panY = if (contentH <= height) tv.top.toFloat() else panY.coerceIn(height - contentH, 0f)
        }
        tv.pivotX = 0f
        tv.pivotY = 0f
        tv.scaleX = zoom
        tv.scaleY = zoom
        tv.translationX = panX - tv.left
        tv.translationY = panY - tv.top
    }

    private val touchConfig = ViewConfiguration.get(context)
    private var dragAxis = TerminalDragAxis.UNDECIDED
    private var downX = 0f
    private var downY = 0f
    private var draggingPane = false
    private var velocity: VelocityTracker? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            velocity?.recycle()
            velocity = if (ev.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER && onPaneDragStart != null &&
                !terminalView.isSelectingText) VelocityTracker.obtain() else null
            dragAxis = TerminalDragAxis.UNDECIDED
            downX = ev.rawX
            downY = ev.rawY
        }
        velocity?.let { tracker ->
            // The view moves during the swipe. Track velocity in screen coordinates.
            val screenEvent = MotionEvent.obtain(ev)
            screenEvent.offsetLocation(ev.rawX - ev.x, ev.rawY - ev.y)
            tracker.addMovement(screenEvent)
            screenEvent.recycle()
        }
        if (ev.pointerCount >= 2 && draggingPane) {
            draggingPane = false
            onPaneDragEnd(0f, true)
        }
        if (ev.pointerCount >= 2 || terminalView.isSelectingText) dragAxis = TerminalDragAxis.VERTICAL
        val handled = super.dispatchTouchEvent(ev)
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            velocity?.recycle()
            velocity = null
            draggingPane = false
        }
        return handled
    }

    private fun startPaneDrag(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_MOVE || velocity == null ||
            dragAxis != TerminalDragAxis.UNDECIDED || terminalView.isSelectingText) return false
        val dx = ev.rawX - downX
        dragAxis = terminalDragAxis(dragAxis, dx, ev.rawY - downY, touchConfig.scaledTouchSlop.toFloat())
        if (dragAxis != TerminalDragAxis.HORIZONTAL || onPaneDragStart?.invoke() != true) return false
        draggingPane = true
        onPaneDrag(dx)
        return true
    }

    // Intercept only once a pane swipe wins; the terminal receives a cancel for its tap/scroll detector.
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = ev.pointerCount >= 2 || startPaneDrag(ev)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        // Touches in the padding or outside a fitted grid can start directly on this view.
        if (startPaneDrag(ev)) return true
        if (draggingPane) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> onPaneDrag(ev.rawX - downX)
                MotionEvent.ACTION_UP -> {
                    val tracker = velocity
                    tracker?.computeCurrentVelocity(1000, touchConfig.scaledMaximumFlingVelocity.toFloat())
                    onPaneDrag(ev.rawX - downX)
                    draggingPane = false
                    onPaneDragEnd(tracker?.xVelocity ?: 0f, false)
                }
                MotionEvent.ACTION_CANCEL -> {
                    draggingPane = false
                    onPaneDragEnd(0f, true)
                }
            }
            return true
        }
        scaleDetector.onTouchEvent(ev)
        return true
    }

    companion object {
        /** Phone-mode text sizes in sp: where it starts, and the range pinching and Settings keep to. */
        const val DEFAULT_TEXT_SP = 13f
        const val MIN_TEXT_SP = 5f
        const val MAX_TEXT_SP = 24f

        /** The room left at each side of the terminal, in dp. */
        const val SIDE_PADDING_DP = 4f
    }

    private inner class ViewClient : TerminalViewClient {
        override fun canPullAtBottom(programScroll: Boolean) = this@TerminalViewport.canPullAtBottom(programScroll)
        override fun onBottomPull(distance: Float) {
            this@TerminalViewport.onBottomPull?.invoke(distance / resources.displayMetrics.density)
        }
        override fun onBottomPullEnd(cancelled: Boolean) = this@TerminalViewport.onBottomPullEnd(cancelled)
        override fun onScale(scale: Float): Float = 1f
        override fun onSingleTapUp(e: MotionEvent) = onTap()
        override fun shouldBackButtonBeMappedToEscape() = false
        override fun shouldEnforceCharBasedInput() = false
        override fun shouldUseCtrlSpaceWorkaround() = false
        override fun isTerminalViewSelected() = true
        override fun copyModeChanged(copyMode: Boolean) = Unit
        override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
            onTyped()
            val send = onRemoteKey ?: return false
            if (keyCode != KeyEvent.KEYCODE_ESCAPE) return false
            // Read the sticky modifiers even if the hardware keyboard also holds them.
            val ctrl = readControlKey() or e.isCtrlPressed
            val alt = readAltKey() or e.isAltPressed
            terminalView.jumpToBottom()
            send(escapeKey(ctrl = ctrl, alt = alt, shift = readShiftKey() or e.isShiftPressed))
            return true
        }
        override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
        override fun onLongPress(event: MotionEvent) = false
        override fun readControlKey(): Boolean = stickyCtrl.also { if (it) consume() }
        override fun readAltKey(): Boolean = stickyAlt.also { if (it) consume() }
        override fun readShiftKey(): Boolean = stickyShift.also { if (it) consume() }
        override fun readFnKey() = false
        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
            onTyped()
            return false
        }
        override fun onEmulatorSet() = Unit
        override fun onScrollbackChanged(rows: Int) = this@TerminalViewport.onScrollbackChanged(rows)
        override fun logError(tag: String?, message: String?) = Unit
        override fun logWarn(tag: String?, message: String?) = Unit
        override fun logInfo(tag: String?, message: String?) = Unit
        override fun logDebug(tag: String?, message: String?) = Unit
        override fun logVerbose(tag: String?, message: String?) = Unit
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
        override fun logStackTrace(tag: String?, e: Exception?) = Unit

        private fun escapeKey(ctrl: Boolean, alt: Boolean, shift: Boolean): RemoteKey {
            val mods = listOfNotNull("shift".takeIf { shift }, "ctrl".takeIf { ctrl }, "alt".takeIf { alt })
            return RemoteKey.ESCAPE.copy(mods = mods.joinToString("+"))
        }

        private fun consume() {
            if (modifiers.oneShotArmed) post {
                modifiers.clear()
                onModifiersConsumed()
            }
        }
    }
}
