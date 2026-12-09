/*
 * Copyright 2025 Squircle CE contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.blacksquircle.ui.feature.editor.ui.editor.view

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import com.blacksquircle.ui.feature.editor.R
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.getComponent
import io.github.rosemoe.sora.R as SoraR
import io.github.rosemoe.sora.widget.CodeEditor as SoraEditor
import kotlin.math.abs

/** Horizontal navigation in the document chain, whose head node is the file drawer. */
enum class SwipeDirection { PREV_DOCUMENT, NEXT_DOCUMENT }

/**
 * Changes:
 * - Changed default cursor width
 * - Changed divider and linenumber margins
 * - Changed vertical scroll thumb's drawable
 * - Added support for minimum gutter width
 * - Added scroll X and Y coordinates in [Content]
 * - Added cleaner version of [setNonPrintablePaintingFlags]
 * - Disabled cursor animation
 * - Disabled line number panel
 * - Disabled bold matching delimiters
 * - Disabled round background for text selection
 * - Disabled block lines in word wrap mode
 * - Disabled horizontal scrollbar
 * - Enabled sticky text selection
 */
internal class CodeEditor @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = SoraR.attr.codeEditorStyle,
) : SoraEditor(context, attrs, defStyleAttr) {

    override fun initialize(attrs: AttributeSet?, defStyleAttr: Int, defStyleRes: Int) {
        super.initialize(attrs, defStyleAttr, defStyleRes)
        lineNumberMarginLeft = DIVIDER_MARGIN_LEFT * dpUnit
        setDividerMargin(
            DIVIDER_MARGIN_LEFT * dpUnit,
            DIVIDER_MARGIN_RIGHT * dpUnit,
        )
        setCursorWidth(CURSOR_WIDTH * dpUnit)
        isDisplayLnPanel = false
        isCursorAnimationEnabled = false
        isStickyTextSelection = true

        isHorizontalScrollBarEnabled = false
        isVerticalScrollBarEnabled = true
        verticalExtraSpaceFactor = 0.7f

        props.drawSideBlockLine = false
        props.enableRoundTextBackground = false
        props.boldMatchingDelimiters = false

        getComponent<EditorAutoCompletion>().apply {
            setLayout(SquircleCompletion())
            setAdapter(SquircleCompletion.Adapter())
        }
    }

    override fun applyAttributeSets(attrs: AttributeSet?, defStyleAttr: Int, defStyleRes: Int) {
        super.applyAttributeSets(attrs, defStyleAttr, defStyleRes)
        verticalScrollbarThumbDrawable = context.getDrawable(R.drawable.scroll_thumb)
    }

    override fun measureLineNumber(): Float {
        val minGutterWidth = MIN_GUTTER_WIDTH * dpUnit
        val gutterWidth = super.measureLineNumber()
        return if (gutterWidth < minGutterWidth) {
            minGutterWidth
        } else {
            gutterWidth
        }
    }

    /**
     * Horizontal swipe arbitration at the editor boundary.
     *
     * The document chain is [drawer(head)] -> file[0] -> file[1] -> ... , so a right swipe
     * navigates to the previous node and a left swipe to the next. The drawer is reached by
     * swiping right from the first file.
     *
     * The editor consumes horizontal drags itself to scroll long code lines. We only observe
     * (never consume) and report edge swipes:
     * - Swipe right starting in the gutter: previous node (drawer when no earlier file).
     * - Swipe left in content when scrolled fully right: next node.
     * A right swipe that does not start in the gutter is left to the editor, so it never
     * opens the drawer by accident from the middle of the content.
     * Otherwise the gesture is left untouched for the editor's own horizontal scrolling.
     *
     * Dragging a selection handle or scrollbar is an editor gesture, not an edge swipe, so
     * those drags are excluded before any edge detection runs.
     */
    var onEdgeSwipe: ((SwipeDirection) -> Unit)? = null

    private var downX = 0f
    private var downY = 0f
    private var edgeArmed = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                edgeArmed = true
            }
            MotionEvent.ACTION_MOVE -> {
                // A held selection handle or scrollbar means the editor owns this gesture,
                // for example extending a selection by dragging the right handle.
                if (getEventHandler().handlingMotions()) {
                    edgeArmed = false
                }
                if (edgeArmed) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    val slop = SWIPE_SLOP_DP * dpUnit
                    if (abs(dx) > abs(dy) && abs(dx) > slop) {
                        val atRightEdge = scroller.currX >= scrollMaxX
                        when {
                            // A right swipe must start within the leftmost 1/6 of the viewport.
                            dx > 0 && downX <= width.toFloat() / EDGE_SWIPE_WIDTH_DIVISOR ->
                                onEdgeSwipe?.invoke(SwipeDirection.PREV_DOCUMENT)
                            dx < 0 && atRightEdge ->
                                onEdgeSwipe?.invoke(SwipeDirection.NEXT_DOCUMENT)
                        }
                        edgeArmed = false // report once per gesture
                    } else if (abs(dy) > slop) {
                        edgeArmed = false // vertical scroll, not an edge swipe
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> edgeArmed = false
        }
        // Observe only; never consume. The editor keeps handling the gesture for scrolling.
        return super.dispatchTouchEvent(event)
    }

    fun setShowInvisibleChars(whether: Boolean) {
        nonPrintablePaintingFlags = if (whether) {
            FLAG_DRAW_WHITESPACE_LEADING or
                FLAG_DRAW_WHITESPACE_INNER or
                FLAG_DRAW_WHITESPACE_IN_SELECTION or
                FLAG_DRAW_WHITESPACE_TRAILING or
                FLAG_DRAW_LINE_SEPARATOR
        } else {
            0
        }
    }

    companion object {
        private const val MIN_GUTTER_WIDTH = 28
        private const val DIVIDER_MARGIN_LEFT = 2
        private const val DIVIDER_MARGIN_RIGHT = 4
        private const val CURSOR_WIDTH = 2
        private const val SWIPE_SLOP_DP = 56

        /** A right swipe must start within 1/N of the viewport width, measured from the left. */
        private const val EDGE_SWIPE_WIDTH_DIVISOR = 6
    }
}
