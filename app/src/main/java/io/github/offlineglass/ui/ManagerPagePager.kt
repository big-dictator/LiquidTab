package io.github.offlineglass.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Hosts the manager's root pages and their predictive-back navigation state.
 * Bottom-bar clicks animate the pager, while a direct horizontal swipe updates
 * the selected bottom-bar item after the page settles.
 */
@Composable
internal fun rememberManagerPagerState(
    selectedPage: ManagerPage,
    onSelectedPage: (ManagerPage) -> Unit,
): PagerState {
    val pages = ManagerPage.available
    val pagerState = rememberPagerState(
        initialPage = pages.indexOf(selectedPage).coerceAtLeast(0),
        pageCount = { pages.size },
    )
    val currentSelectedPage by rememberUpdatedState(selectedPage)
    val currentOnSelectedPage by rememberUpdatedState(onSelectedPage)

    LaunchedEffect(selectedPage) {
        val target = pages.indexOf(selectedPage).coerceAtLeast(0)
        if (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f) {
            pagerState.animateScrollToPage(target)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val settled = pages[page]
                if (settled != currentSelectedPage) currentOnSelectedPage(settled)
            }
    }

    return pagerState
}

@Composable
internal fun BoxScope.ManagerPagePager(
    pagerState: PagerState,
    modifier: Modifier = Modifier,
    allowSwipe: Boolean = true,
    content: @Composable (ManagerPage) -> Unit,
) {
    val pages = ManagerPage.available
    HorizontalPager(
        state = pagerState,
        userScrollEnabled = allowSwipe && LocalManagerSliderGesture.current?.active != true,
        modifier = modifier,
        // Three bounded root pages: retain adjacent state instead of rebuilding
        // entire glass/control trees on repeated bottom-bar switches.
        beyondViewportPageCount = 1,
        key = { pages[it].name },
    ) { page ->
        content(pages[page])
    }
}


/** Keep the header aligned with the same drag and settling motion as the page content. */
@Composable
internal fun ManagerPagerTopBar(
    pagerState: PagerState,
    content: @Composable (ManagerPage) -> Unit,
) {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val activePage = pagerState.currentPage
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        ManagerPage.available.forEachIndexed { index, page ->
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        translationX = (index - pagerState.currentPage - pagerState.currentPageOffsetFraction) *
                            size.width * direction
                    }
                    .then(if (index == activePage) Modifier else Modifier.semantics { hideFromAccessibility() }
                        .layout { measurable, constraints ->
                            val header = measurable.measure(constraints)
                            layout(header.width, constraints.minHeight) { header.place(0, 0) }
                        }),
            ) {
                content(page)
            }
        }
    }
}
