package com.creatix.chatapp.ui

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.creatix.chatapp.i18n.I18n

/**
 * بيفتح الشات على آخر رسالة (من غير أنيميشن)، وبعد كده لو وصلت رسالة جديدة وانت قريب من الآخر بينزل معاها.
 * لو انت طالع فوق بتقرا رسايل قديمة مبينزلش بيك.
 * [itemCount] = عدد عناصر القايمة اللي آخرها هو آخر رسالة (أو مؤشر الكتابة في شات الـ AI).
 */
@Composable
fun AutoScrollToBottom(listState: LazyListState, itemCount: Int) {
    var prevCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(itemCount) {
        if (itemCount <= 0) { prevCount = 0; return@LaunchedEffect }
        val last = itemCount - 1
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        val wasAtBottom = prevCount == 0 || lastVisible >= prevCount - 2
        val jump = last - (lastVisible.coerceAtLeast(0))
        if (wasAtBottom) {
            if (prevCount == 0 || jump > 4) listState.scrollToItem(last) else listState.animateScrollToItem(last)
            // لو آخر رسالة طويلة، نزّل لآخرها فعلًا
            listState.scrollBy(1_000_000f)
        }
        prevCount = itemCount
    }
}

/** زرار دايري صغير بسهم لتحت، بيظهر لما تكون طالع فوق، وضغطة واحدة بتنزلك لآخر رسالة. */
@Composable
fun ScrollToBottomButton(listState: LazyListState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val show by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible < info.totalItemsCount - 3
        }
    }
    if (show) {
        SmallFloatingActionButton(
            onClick = {
                scope.launch {
                    val last = listState.layoutInfo.totalItemsCount - 1
                    if (last >= 0) {
                        listState.scrollToItem(last)
                        listState.scrollBy(1_000_000f)
                    }
                }
            },
            modifier = modifier.padding(12.dp)
        ) {
            Icon(painterResource(R.drawable.ic_app_fwd), contentDescription = I18n.s(R.string.jump_latest_message))
        }
    }
}
