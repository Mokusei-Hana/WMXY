package com.sakiyui.dormhome.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sakiyui.dormhome.core.viewmodel.DormAppViewModel
import com.sakiyui.dormhome.ui.components.DormCard
import com.sakiyui.dormhome.ui.icons.DormIcons
import com.sakiyui.dormhome.ui.theme.DormTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomPickerSheet(
    viewModel: DormAppViewModel,
    onDismiss: () -> Unit
) {
    val colors = DormTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val picker by viewModel.roomPicker.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.openRoomPicker()
    }

    val zoneRows = remember(picker.zones) { picker.zones.chunked(2) }
    val buildingRows = remember(picker.buildings) { picker.buildings.chunked(2) }
    val floorRows = remember(picker.floors) { picker.floors.chunked(2) }
    val roomRows = remember(picker.rooms) { picker.rooms.chunked(2) }

    ModalBottomSheet(
        onDismissRequest = { if (picker.queryingRoomId == null) onDismiss() },
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("选择宿舍房间", color = colors.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                        Text("依次选择校区、楼栋、楼层与房间", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    Surface(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(enabled = picker.queryingRoomId == null, onClick = onDismiss),
                        shape = CircleShape,
                        color = colors.surfaceSubtle
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(DormIcons.Close, "关闭", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // 1. 校区
            item(key = "step_zone_header") {
                StepHeaderRow(
                    index = 1,
                    title = "校区 / 宿舍区",
                    selection = picker.selectedZone?.name,
                    loading = picker.loadingStep == 1
                )
            }
            if (picker.zones.isEmpty() && picker.loadingStep != 1) {
                item(key = "zone_empty") {
                    Text("暂无可选校区", color = colors.textSecondary, fontSize = 12.sp)
                }
            } else {
                items(
                    items = zoneRows,
                    key = { row -> "z_${row.first().id}" }
                ) { row ->
                    OptionChipRow(
                        row = row,
                        selected = picker.selectedZone,
                        label = { it.name },
                        onSelect = { viewModel.selectPickerZone(it) }
                    )
                }
            }

            // 2. 楼栋
            if (picker.selectedZone != null) {
                item(key = "step_building_header") {
                    StepHeaderRow(
                        index = 2,
                        title = "楼栋",
                        selection = picker.selectedBuilding?.name,
                        loading = picker.loadingStep == 2
                    )
                }
                if (picker.buildings.isEmpty() && picker.loadingStep != 2) {
                    item(key = "building_empty") {
                        Text("该校区暂无可选楼栋", color = colors.textSecondary, fontSize = 12.sp)
                    }
                } else {
                    items(
                        items = buildingRows,
                        key = { row -> "b_${row.first().id}" }
                    ) { row ->
                        OptionChipRow(
                            row = row,
                            selected = picker.selectedBuilding,
                            label = { it.name },
                            onSelect = { viewModel.selectPickerBuilding(it) }
                        )
                    }
                }
            }

            // 3. 楼层
            if (picker.selectedBuilding != null) {
                item(key = "step_floor_header") {
                    StepHeaderRow(
                        index = 3,
                        title = "楼层",
                        selection = picker.selectedFloor?.name,
                        loading = picker.loadingStep == 3
                    )
                }
                if (picker.floors.isEmpty() && picker.loadingStep != 3) {
                    item(key = "floor_empty") {
                        Text("该楼栋暂无可选楼层", color = colors.textSecondary, fontSize = 12.sp)
                    }
                } else {
                    items(
                        items = floorRows,
                        key = { row -> "f_${row.first().id}" }
                    ) { row ->
                        OptionChipRow(
                            row = row,
                            selected = picker.selectedFloor,
                            label = { it.name },
                            onSelect = { viewModel.selectPickerFloor(it) }
                        )
                    }
                }
            }

            // 4. 房间（按行懒加载，避免整层几十个房间一次性组合）
            if (picker.selectedFloor != null) {
                item(key = "step_room_header") {
                    StepHeaderRow(
                        index = 4,
                        title = "房间",
                        selection = "点击房间立即查询",
                        loading = picker.loadingStep == 4
                    )
                }
                if (picker.rooms.isEmpty() && picker.loadingStep != 4) {
                    item(key = "room_empty") {
                        Text("该楼层暂无可选房间", color = colors.textSecondary, fontSize = 12.sp)
                    }
                } else {
                    items(
                        items = roomRows,
                        key = { row -> "r_${row.first().id}" }
                    ) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { room ->
                                val isQuerying = picker.queryingRoomId == room.id
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = picker.queryingRoomId == null) {
                                            viewModel.selectPickerRoom(room, onSuccess = onDismiss)
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isQuerying) colors.actionBlue.copy(alpha = 0.14f) else colors.surfaceSubtle,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isQuerying) colors.actionBlue.copy(alpha = 0.42f) else Color.Transparent
                                    )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (isQuerying) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = colors.actionBlue
                                            )
                                        } else {
                                            Text(
                                                text = room.name,
                                                color = colors.textPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            picker.errorMessage?.let { err ->
                item(key = "error_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.dangerRed.copy(alpha = 0.10f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(DormIcons.Warning, null, tint = colors.dangerRed, modifier = Modifier.size(16.dp))
                            Text(err, color = colors.dangerRed, fontSize = 12.sp)
                        }
                    }
                }
            }

            picker.queryingRoomId?.let { qId ->
                item(key = "querying_banner") {
                    val roomName = picker.rooms.firstOrNull { it.id == qId }?.name ?: ""
                    DormCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.actionBlue
                            )
                            Text("正在读取 $roomName 实时水电…", color = colors.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepHeaderRow(
    index: Int,
    title: String,
    selection: String?,
    loading: Boolean
) {
    val colors = DormTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(colors.actionBlue),
            contentAlignment = Alignment.Center
        ) {
            Text("$index", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text(title, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = colors.actionBlue)
        } else if (!selection.isNullOrEmpty()) {
            Text(selection, color = colors.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun <T> OptionChipRow(
    row: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    val colors = DormTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        row.forEach { item ->
            val isSel = item == selected
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(item) },
                shape = RoundedCornerShape(12.dp),
                color = if (isSel) colors.actionBlue.copy(alpha = 0.14f) else colors.surfaceSubtle,
                border = BorderStroke(1.dp, if (isSel) colors.actionBlue.copy(alpha = 0.42f) else Color.Transparent)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label(item),
                        color = if (isSel) colors.actionBlue else colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}
