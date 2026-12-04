package com.sakiyui.dormhome.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sakiyui.dormhome.core.network.OneCardAccount
import com.sakiyui.dormhome.core.network.OneCardSnapshot
import com.sakiyui.dormhome.core.network.OneCardStatus
import com.sakiyui.dormhome.core.network.OneCardTradeItem
import com.sakiyui.dormhome.core.network.OneCardWalletBreakdown
import com.sakiyui.dormhome.core.storage.PersistedState
import com.sakiyui.dormhome.core.viewmodel.AppUiState
import com.sakiyui.dormhome.core.viewmodel.DormAppViewModel
import com.sakiyui.dormhome.ui.components.DormCard
import com.sakiyui.dormhome.ui.components.SectionHeader
import com.sakiyui.dormhome.ui.icons.DormIcons
import com.sakiyui.dormhome.ui.theme.DormTheme
import java.time.YearMonth
import java.util.Locale

@Composable
fun CampusCardScreen(
    persisted: PersistedState,
    ui: AppUiState,
    viewModel: DormAppViewModel,
    onBack: () -> Unit
) {
    val colors = DormTheme.colors
    val isDemo = persisted.isDemoMode
    val isLoggedIn = persisted.isLoggedIn
    var demoSelectedMonth by remember { mutableStateOf(YearMonth.now()) }
    val activeMonth = if (isDemo) demoSelectedMonth else ui.selectedMonth

    val snapshot: OneCardSnapshot? = remember(isDemo, ui.cardOverview, persisted.oneCardSnapshot) {
        when {
            isDemo -> OneCardSnapshot.demo
            else -> ui.cardOverview ?: persisted.oneCardSnapshot
        }
    }

    val multiCards: List<OneCardAccount> = remember(isDemo, ui.multiCards, snapshot) {
        when {
            isDemo -> OneCardSnapshot.demo.multiCards
            ui.multiCards.isNotEmpty() -> ui.multiCards
            else -> snapshot?.multiCards.orEmpty()
        }
    }

    val trades: List<OneCardTradeItem> = remember(isDemo, demoSelectedMonth, ui.trades) {
        if (isDemo) OneCardTradeItem.demoList(demoSelectedMonth) else ui.trades
    }

    val recentMonths = remember {
        val now = YearMonth.now()
        (0 until 6).map { now.minusMonths(it.toLong()) }
    }

    LaunchedEffect(isLoggedIn) {
        if (isLoggedIn) {
            if (ui.cardOverview == null && !ui.isLoadingCard) {
                viewModel.refreshOneCard(silent = true)
            } else if (ui.trades.isEmpty() && !ui.isLoadingTrades && ui.tradesError == null) {
                viewModel.loadTrades(ui.selectedMonth, reset = true)
            }
        }
    }

    val isRefreshingAny = ui.isLoadingCard || ui.isLoadingTrades

    SecondaryScreenScaffold(
        title = "校园一卡通",
        onBack = onBack,
        trailing = {
            if (isLoggedIn) {
                Surface(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isRefreshingAny) {
                            viewModel.refreshOneCard(silent = false)
                        },
                    shape = CircleShape,
                    color = colors.surfaceElevated,
                    border = BorderStroke(0.8.dp, colors.cardBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isRefreshingAny) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.campusPurple
                            )
                        } else {
                            Icon(
                                imageVector = DormIcons.Refresh,
                                contentDescription = "刷新校园卡",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. 渐变校园卡主卡片
            CampusCardHero(
                snapshot = snapshot,
                isDemo = isDemo,
                isLoggedIn = isLoggedIn,
                isLoading = ui.isLoadingCard,
                syncText = if (isDemo) "演示数据" else persisted.lastOneCardSyncText,
                fallbackName = persisted.userName,
                multiCards = multiCards,
                selectedCardId = ui.selectedCardId ?: persisted.selectedCardId,
                onSwitchCard = { cardId ->
                    if (!isDemo) viewModel.switchOneCard(cardId)
                }
            )

            if (!isLoggedIn && !isDemo) {
                UnauthenticatedCardPrompt(onLoginClick = { viewModel.openLogin() })
                return@Column
            }

            // 2. 概览错误横幅
            if (!isDemo && ui.cardError != null) {
                OneCardErrorBanner(
                    message = ui.cardError,
                    onRetry = { viewModel.refreshOneCard(silent = false) }
                )
            }

            // 3. 钱包资产细分（可折叠，有有效数据时展示）
            val breakdown = snapshot?.walletBreakdown
            if (breakdown != null && breakdown.hasAnyValue) {
                WalletBreakdownCard(breakdown = breakdown)
            }

            // 4. 月份切换与本地月度收支汇总
            MonthlyOverviewSection(
                months = recentMonths,
                selectedMonth = activeMonth,
                trades = trades,
                onSelectMonth = { month ->
                    if (isDemo) {
                        demoSelectedMonth = month
                    } else if (month != ui.selectedMonth) {
                        viewModel.loadTrades(month, reset = true)
                    }
                }
            )

            // 5. 消费流水列表
            TradesListSection(
                trades = trades,
                isLoading = !isDemo && ui.isLoadingTrades,
                isLoadingMore = !isDemo && ui.isLoadingMoreTrades,
                hasMore = !isDemo && ui.hasMoreTrades,
                errorMessage = if (isDemo) null else ui.tradesError,
                onRetry = { viewModel.loadTrades(activeMonth, reset = true) },
                onLoadMore = { viewModel.loadMoreTrades() }
            )
        }
    }
}

@Composable
private fun CampusCardHero(
    snapshot: OneCardSnapshot?,
    isDemo: Boolean,
    isLoggedIn: Boolean,
    isLoading: Boolean,
    syncText: String,
    fallbackName: String?,
    multiCards: List<OneCardAccount>,
    selectedCardId: String?,
    onSwitchCard: (String) -> Unit
) {
    val colors = DormTheme.colors
    var cardMenuExpanded by remember { mutableStateOf(false) }

    val info = snapshot?.info
    val status = info?.status
    val schoolTitle = info?.schoolName?.takeIf { it.isNotBlank() } ?: "校园一卡通"
    val balanceText = when {
        info != null -> formatMoney(info.totalBalance)
        isLoading -> "…"
        else -> "—"
    }
    val balanceLabel = if (info?.customerCode == "2888") "主钱包余额" else "卡内余额"
    val statusDotColor = when {
        isDemo -> colors.warningAmber
        status == null -> Color.White.copy(alpha = 0.65f)
        status == OneCardStatus.NORMAL -> colors.onlineGreen
        status == OneCardStatus.LOST || status == OneCardStatus.DISABLED -> colors.dangerRed
        status == OneCardStatus.FROZEN || status == OneCardStatus.GRAY -> colors.warningAmber
        else -> Color.White.copy(alpha = 0.7f)
    }
    val statusLabel = when {
        isDemo -> "演示数据"
        !isLoggedIn -> "未登录"
        status != null -> status.label
        isLoading -> "同步中"
        else -> "待刷新"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(30.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF6D28D9),
                        Color(0xFF9333EA),
                        Color(0xFF4F46E5)
                    )
                )
            )
            .drawWithCache {
                val glowBrush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.14f),
                    radius = size.width * 0.52f
                )
                onDrawBehind {
                    drawRect(glowBrush)
                }
            }
            .padding(22.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 顶部：学校名 + 多卡切换 + 状态胶囊
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                if (multiCards.size > 1) {
                                    Modifier.clickable { cardMenuExpanded = true }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = DormIcons.School,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = schoolTitle,
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (multiCards.size > 1) {
                            Icon(
                                imageVector = DormIcons.UnfoldMore,
                                contentDescription = "切换卡片",
                                tint = Color.White.copy(alpha = 0.86f),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = cardMenuExpanded,
                        onDismissRequest = { cardMenuExpanded = false }
                    ) {
                        multiCards.forEach { card ->
                            val isSelected = card.id == selectedCardId ||
                                (selectedCardId == null && card.isDefault)
                            DropdownMenuItem(
                                text = { Text(card.cardName.ifBlank { "校园卡 ${card.id}" }) },
                                leadingIcon = if (isSelected) {
                                    { Icon(DormIcons.Check, null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                onClick = {
                                    cardMenuExpanded = false
                                    onSwitchCard(card.id)
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.18f),
                    border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.24f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = statusLabel,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 中部：核心余额 + 补助 / 待领款胶囊
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = balanceLabel,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (isLoggedIn || isDemo) {
                        Text(
                            text = syncText,
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 11.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "¥",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    Text(
                        text = balanceText,
                        color = Color.White,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1
                    )
                }

                val hasSubsidy = (info?.subsidyFare ?: 0.0) > 0.004
                val unclaimed = snapshot?.unclaimed
                val hasUnclaimed = unclaimed != null && unclaimed.count > 0 && unclaimed.totalAmount > 0.004
                if (hasSubsidy || hasUnclaimed) {
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasSubsidy) {
                            val currentInfo = info!!
                            val subPrefix = if (currentInfo.customerCode == "2888") "补助" else "含补助"
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "$subPrefix ¥${formatMoney(currentInfo.subsidyFare)}",
                                    color = Color.White.copy(alpha = 0.95f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (hasUnclaimed) {
                            val currentUnclaimed = unclaimed!!
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFFBBF24).copy(alpha = 0.28f),
                                border = BorderStroke(0.6.dp, Color(0xFFFDE68A).copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = "待领 ¥${formatMoney(currentUnclaimed.totalAmount)} · ${currentUnclaimed.count}笔",
                                    color = Color(0xFFFEF3C7),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 底部：姓名 · 学号/卡号 + 有效期 + NFC 图标
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val holderLine = buildString {
                        val name = info?.holderName?.takeIf { it.isNotBlank() }
                            ?: fallbackName?.takeIf { it.isNotBlank() }
                            ?: if (isLoggedIn) "已登录" else "未登录"
                        append(name)
                        val cardNo = info?.outid?.takeIf { it.isNotBlank() }
                        if (cardNo != null) {
                            append(" · ")
                            append(cardNo)
                        }
                    }
                    Text(
                        text = holderLine,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val expiry = info?.expiryDate?.takeIf { it.isNotBlank() }
                    if (expiry != null) {
                        Text(
                            text = "有效期至 $expiry",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }

                Icon(
                    imageVector = DormIcons.Contactless,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun UnauthenticatedCardPrompt(onLoginClick: () -> Unit) {
    val colors = DormTheme.colors
    DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = CircleShape,
                color = colors.campusPurple.copy(alpha = 0.14f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = DormIcons.CreditCard,
                        contentDescription = null,
                        tint = colors.campusPurple,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Text(
                text = "登录后查看校园一卡通",
                color = colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "复用完美校园登录态，实时查询余额、待领补助与月度消费流水",
                color = colors.textSecondary,
                fontSize = 12.sp
            )
            Button(
                onClick = onLoginClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .height(46.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.campusPurple)
            ) {
                Text("登录完美校园账号", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun OneCardErrorBanner(
    message: String,
    onRetry: () -> Unit
) {
    val colors = DormTheme.colors
    DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = DormIcons.Warning,
                contentDescription = null,
                tint = colors.dangerRed,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                color = colors.textPrimary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onRetry),
                shape = CircleShape,
                color = colors.campusPurple.copy(alpha = 0.15f)
            ) {
                Text(
                    text = "重试",
                    color = colors.campusPurple,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun WalletBreakdownCard(breakdown: OneCardWalletBreakdown) {
    val colors = DormTheme.colors
    var expanded by remember { mutableStateOf(false) }

    val items = remember(breakdown) {
        buildList {
            breakdown.cardMainFare?.let { add("卡主钱包" to it) }
            breakdown.onlineMainFare?.let { add("线上主钱包" to it) }
            breakdown.cardSubsidyFare?.let { add("卡补助" to it) }
            breakdown.onlineSubsidyFare?.let { add("线上补助" to it) }
            breakdown.frozenFare?.let { add("冻结金额" to it) }
            if (isEmpty()) {
                breakdown.balance?.let { add("账户余额" to it) }
            }
        }
    }

    DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = DormIcons.CreditCard,
                        contentDescription = null,
                        tint = colors.campusPurple,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "钱包资产细分",
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = if (expanded) "收起" else "展开",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = colors.cardBorder)
                    items.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            row.forEach { (label, amount) ->
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = label,
                                        color = colors.textSecondary,
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = "¥${formatMoney(amount)}",
                                        color = colors.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        style = TextStyle(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    breakdown.lastFareDate?.takeIf { it.isNotBlank() }?.let { syncTime ->
                        Text(
                            text = "最后同步：$syncTime",
                            color = colors.textTertiary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyOverviewSection(
    months: List<YearMonth>,
    selectedMonth: YearMonth,
    trades: List<OneCardTradeItem>,
    onSelectMonth: (YearMonth) -> Unit
) {
    val colors = DormTheme.colors
    val currentYear = remember { YearMonth.now().year }

    val monthlyExpense = remember(trades) {
        trades.filter { it.isExpense }.sumOf { it.amount }
    }
    val monthlyIncome = remember(trades) {
        trades.filter { !it.isExpense }.sumOf { it.amount }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = "消费流水")

        // 最近 6 个月横向切换胶囊
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            months.forEach { month ->
                val selected = month == selectedMonth
                val label = if (month.year == currentYear) {
                    "${month.monthValue}月"
                } else {
                    "${month.year % 100}年${month.monthValue}月"
                }
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSelectMonth(month) },
                    shape = CircleShape,
                    color = if (selected) colors.campusPurple.copy(alpha = 0.16f) else colors.surfaceSubtle,
                    border = BorderStroke(
                        1.dp,
                        if (selected) colors.campusPurple.copy(alpha = 0.45f) else Color.Transparent
                    )
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.campusPurple else colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // 本地月度收支汇总卡片
        DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("当月支出", color = colors.textSecondary, fontSize = 11.sp)
                    Text(
                        text = "¥${formatMoney(monthlyExpense)}",
                        color = colors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(30.dp)
                        .background(colors.cardBorder)
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("当月收入", color = colors.textSecondary, fontSize = 11.sp)
                    Text(
                        text = "¥${formatMoney(monthlyIncome)}",
                        color = colors.onlineGreen,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                Text(
                    text = "${trades.size} 笔",
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun TradesListSection(
    trades: List<OneCardTradeItem>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit
) {
    val colors = DormTheme.colors

    when {
        isLoading && trades.isEmpty() -> {
            DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.2.dp,
                        color = colors.campusPurple
                    )
                    Text("正在加载消费流水…", color = colors.textSecondary, fontSize = 12.sp)
                }
            }
        }

        errorMessage != null && trades.isEmpty() -> {
            DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 26.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(DormIcons.Warning, null, tint = colors.dangerRed, modifier = Modifier.size(24.dp))
                    Text(errorMessage, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onRetry),
                        shape = CircleShape,
                        color = colors.campusPurple.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "重新加载",
                            color = colors.campusPurple,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        trades.isEmpty() -> {
            DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(DormIcons.History, null, tint = colors.textTertiary, modifier = Modifier.size(26.dp))
                    Text("本月暂无消费记录", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("可切换其他月份查看历史流水", color = colors.textSecondary, fontSize = 12.sp)
                }
            }
        }

        else -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        trades.forEachIndexed { index, item ->
                            TradeRow(item = item)
                            if (index < trades.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = colors.cardBorder
                                )
                            }
                        }
                    }
                }

                if (hasMore) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !isLoadingMore, onClick = onLoadMore),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(0.8.dp, colors.cardBorder)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoadingMore) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.campusPurple
                                )
                            } else {
                                Text(
                                    text = "加载更多",
                                    color = colors.campusPurple,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TradeRow(item: OneCardTradeItem) {
    val colors = DormTheme.colors
    val badgeTint = if (item.isExpense) colors.campusPurple else colors.onlineGreen
    val amountText = (if (item.isExpense) "-¥" else "+¥") + formatMoney(item.amount)
    val amountColor = if (item.isExpense) colors.textPrimary else colors.onlineGreen

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = badgeTint.copy(alpha = 0.14f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (item.isExpense) DormIcons.CreditCard else DormIcons.Add,
                    contentDescription = null,
                    tint = badgeTint,
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title.ifBlank { "校园卡交易" },
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.cardTypeLabel.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceSubtle
                    ) {
                        Text(
                            text = item.cardTypeLabel,
                            color = colors.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (item.terminalName.isNotBlank()) {
                Text(
                    text = item.terminalName,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = item.tradeTime.ifBlank { item.payTime },
                color = colors.textTertiary,
                fontSize = 11.sp,
                maxLines = 1
            )
        }

        Text(
            text = amountText,
            color = amountColor,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}

private fun formatMoney(value: Double): String =
    String.format(Locale.US, "%.2f", value)
