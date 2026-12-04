package com.bruhascended.fitapp.ui.settings.fragments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.*
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bruhascended.db.food.entities.FoodEntry
import com.bruhascended.db.food.entities.effectiveDisplayName
import com.bruhascended.db.food.types.NutrientType
import com.bruhascended.db.food.types.QuantityType
import com.bruhascended.db.routine.entities.AutoRoutine
import com.bruhascended.db.routine.entities.AutoRoutineItem
import com.bruhascended.db.routine.entities.AutoRoutineWithItems
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun RoutinesScreen(
    viewModel: RoutinesViewModel,
    onBack: () -> Unit,
    onPickTime: (hour: Int, minute: Int, onSelected: (hour: Int, minute: Int) -> Unit) -> Unit,
    onPickDateRange: (start: Long, end: Long, onSelected: (start: Long, end: Long) -> Unit) -> Unit
) {
    var activeScreen by remember { mutableStateOf(0) } // 0 = list, 1 = form
    var editingRoutine by remember { mutableStateOf<AutoRoutineWithItems?>(null) }

    val routines by viewModel.routines.observeAsState(emptyList())
    val foodHistory by viewModel.foodHistory.observeAsState(emptyList())

    if (activeScreen == 0) {
        RoutinesListContent(
            routines = routines,
            onBack = onBack,
            onCreateClick = {
                editingRoutine = null
                activeScreen = 1
            },
            onEditClick = { routine ->
                editingRoutine = routine
                activeScreen = 1
            },
            onToggleEnabled = { routine, isEnabled ->
                viewModel.toggleRoutine(routine, isEnabled)
            },
            onDeleteClick = { routine ->
                viewModel.deleteRoutine(routine)
            }
        )
    } else {
        RoutineFormContent(
            editingRoutine = editingRoutine,
            foodHistory = foodHistory,
            onBack = { activeScreen = 0 },
            onSave = { routine, items ->
                if (routine.id != null) {
                    viewModel.updateRoutine(routine, items)
                } else {
                    viewModel.insertRoutine(routine, items)
                }
                activeScreen = 0
            },
            onPickTime = onPickTime,
            onPickDateRange = onPickDateRange
        )
    }
}

@Composable
private fun RoutinesListContent(
    routines: List<AutoRoutineWithItems>,
    onBack: () -> Unit,
    onCreateClick: () -> Unit,
    onEditClick: (AutoRoutineWithItems) -> Unit,
    onToggleEnabled: (AutoRoutine, Boolean) -> Unit,
    onDeleteClick: (AutoRoutine) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                modifier = Modifier.statusBarsPadding(),
                title = { Text("Auto-Add Routines", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                backgroundColor = MaterialTheme.colors.background,
                contentColor = MaterialTheme.colors.onBackground,
                elevation = 0.dp
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateClick,
                backgroundColor = MaterialTheme.colors.primary,
                contentColor = MaterialTheme.colors.onPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Routine")
            }
        }
    ) { paddingValues ->
        if (routines.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "No Auto-Routines yet",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colors.onBackground.copy(alpha = 0.8f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Create a routine to automatically log items from your food history at a specified time and schedule.",
                        fontSize = 14.sp,
                        color = MaterialTheme.colors.onBackground.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = onCreateClick,
                        colors = ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.primary)
                    ) {
                        Text("Create Routine", color = MaterialTheme.colors.onPrimary)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(routines) { item ->
                    RoutineCard(
                        item = item,
                        onEditClick = { onEditClick(item) },
                        onToggleEnabled = { isEnabled -> onToggleEnabled(item.routine, isEnabled) },
                        onDeleteClick = { onDeleteClick(item.routine) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RoutineCard(
    item: AutoRoutineWithItems,
    onEditClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        elevation = 2.dp,
        backgroundColor = MaterialTheme.colors.surface
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = item.routine.name.ifEmpty { "Daily Routine" },
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colors.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = formatTime(item.routine.hour, item.routine.minute),
                        fontWeight = FontWeight.Black,
                        fontSize = 24.sp,
                        color = MaterialTheme.colors.primary
                    )
                }
                Switch(
                    checked = item.routine.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colors.primary)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Divider(color = MaterialTheme.colors.onSurface.copy(alpha = 0.08f))
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Days: " + getDaysOfWeekString(item.routine.daysOfWeek),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Active: " + formatDateRange(item.routine.startDate, item.routine.endDate),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f)
            )

            if (item.items.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Auto-Logged Food Items:",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.8f)
                )
                Spacer(modifier = Modifier.height(4.dp))
                item.items.forEach { food ->
                    Text(
                        text = "• ${food.displayTitle ?: food.foodName} (${formatQuantity(food.quantity, food.quantityType)} • ${food.entryCalories} kcal)",
                        fontSize = 13.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.8f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onEditClick) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Edit",
                        tint = MaterialTheme.colors.onSurface.copy(alpha = 0.6f)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colors.error.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@Composable
private fun RoutineFormContent(
    editingRoutine: AutoRoutineWithItems?,
    foodHistory: List<FoodEntry>,
    onBack: () -> Unit,
    onSave: (AutoRoutine, List<AutoRoutineItem>) -> Unit,
    onPickTime: (hour: Int, minute: Int, onSelected: (hour: Int, minute: Int) -> Unit) -> Unit,
    onPickDateRange: (start: Long, end: Long, onSelected: (start: Long, end: Long) -> Unit) -> Unit
) {
    var name by remember { mutableStateOf(editingRoutine?.routine?.name ?: "") }
    var hour by remember { mutableStateOf(editingRoutine?.routine?.hour ?: 8) }
    var minute by remember { mutableStateOf(editingRoutine?.routine?.minute ?: 0) }
    var daysOfWeek by remember { mutableStateOf(editingRoutine?.routine?.daysOfWeek ?: 127) } // Default all days

    var startDate by remember {
        mutableStateOf(
            editingRoutine?.routine?.startDate ?: Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        )
    }

    var endDate by remember {
        mutableStateOf(
            editingRoutine?.routine?.endDate ?: Calendar.getInstance().apply {
                add(Calendar.MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }.timeInMillis
        )
    }

    val addedItems = remember {
        mutableStateListOf<AutoRoutineItem>().apply {
            editingRoutine?.items?.let { addAll(it) }
        }
    }

    var showHistoryDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                modifier = Modifier.statusBarsPadding(),
                title = { Text(if (editingRoutine != null) "Edit Routine" else "Create Routine", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                backgroundColor = MaterialTheme.colors.background,
                contentColor = MaterialTheme.colors.onBackground,
                elevation = 0.dp
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Routine Name") },
                    placeholder = { Text("e.g. Daily Breakfast Shake") },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    backgroundColor = MaterialTheme.colors.surface.copy(alpha = 0.4f)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Schedule & Time", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPickTime(hour, minute) { h, m ->
                                        hour = h
                                        minute = m
                                    }
                                }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Time", fontWeight = FontWeight.Medium)
                            Text(
                                formatTime(hour, minute),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colors.primary
                            )
                        }
                        Divider(color = MaterialTheme.colors.onSurface.copy(alpha = 0.08f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPickDateRange(startDate, endDate) { start, end ->
                                        startDate = start
                                        endDate = end
                                    }
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Date Range", fontWeight = FontWeight.Medium)
                            Text(
                                formatDateRange(startDate, endDate),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colors.primary
                            )
                        }
                    }
                }
            }

            item {
                Text("Select Days of Week", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { index, day ->
                        val isSelected = (daysOfWeek and (1 shl index)) != 0
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) MaterialTheme.colors.primary else MaterialTheme.colors.surface)
                                .border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.12f), CircleShape)
                                .clickable {
                                    daysOfWeek = if (isSelected) {
                                        daysOfWeek and (1 shl index).inv()
                                    } else {
                                        daysOfWeek or (1 shl index)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = day,
                                color = if (isSelected) MaterialTheme.colors.onPrimary else MaterialTheme.colors.onSurface,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Food Items", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    TextButton(onClick = { showHistoryDialog = true }) {
                        Text("+ Add From History")
                    }
                }
            }

            if (addedItems.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .background(
                                MaterialTheme.colors.surface.copy(alpha = 0.2f),
                                RoundedCornerShape(8.dp)
                            )
                            .border(
                                1.dp,
                                MaterialTheme.colors.onSurface.copy(alpha = 0.08f),
                                RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No foods added yet. Add from your history above.",
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(addedItems) { food ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        backgroundColor = MaterialTheme.colors.surface,
                        elevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    food.displayTitle ?: food.foodName,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "${formatQuantity(food.quantity, food.quantityType)} • ${food.entryCalories} kcal",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f)
                                )
                            }
                            IconButton(onClick = { addedItems.remove(food) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Remove Item",
                                    tint = MaterialTheme.colors.error.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        val routine = AutoRoutine(
                            id = editingRoutine?.routine?.id,
                            name = name,
                            hour = hour,
                            minute = minute,
                            daysOfWeek = daysOfWeek,
                            startDate = startDate,
                            endDate = endDate,
                            isEnabled = editingRoutine?.routine?.isEnabled ?: true
                        )
                        onSave(routine, addedItems.toList())
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.primary),
                    shape = RoundedCornerShape(8.dp),
                    enabled = addedItems.isNotEmpty()
                ) {
                    Text("Save Routine", color = MaterialTheme.colors.onPrimary, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (showHistoryDialog) {
            HistoryPickerDialog(
                foodHistory = foodHistory,
                onDismiss = { showHistoryDialog = false },
                onItemSelected = { foodEntry ->
                    val item = AutoRoutineItem(
                        routineId = editingRoutine?.routine?.id ?: 0L,
                        foodName = foodEntry.food.foodName,
                        calories = foodEntry.food.calories,
                        entryCalories = foodEntry.entry.calories,
                        quantity = foodEntry.entry.quantity,
                        quantityType = foodEntry.entry.quantityType,
                        weightInfo = foodEntry.food.weightInfo,
                        nutrientInfo = foodEntry.food.nutrientInfo,
                        displayTitle = foodEntry.food.effectiveDisplayName()
                    )
                    addedItems.add(item)
                    showHistoryDialog = false
                }
            )
        }
    }
}

@Composable
private fun HistoryPickerDialog(
    foodHistory: List<FoodEntry>,
    onDismiss: () -> Unit,
    onItemSelected: (FoodEntry) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredHistory = remember(searchQuery, foodHistory) {
        val uniqueMap = mutableMapOf<String, FoodEntry>()
        // Deduplicate logs by unique combination of name + quantity + calories to avoid listing identical duplicates
        foodHistory.forEach { entry ->
            val key = "${entry.food.foodName}_${entry.entry.quantity}_${entry.entry.calories}"
            if (!uniqueMap.containsKey(key)) {
                uniqueMap[key] = entry
            }
        }
        val list = uniqueMap.values.toList()

        if (searchQuery.isBlank()) {
            list
        } else {
            list.filter {
                it.food.foodName.contains(searchQuery, ignoreCase = true) ||
                        (it.food.displayTitle?.contains(searchQuery, ignoreCase = true) == true)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.8f),
            shape = RoundedCornerShape(16.dp),
            backgroundColor = MaterialTheme.colors.surface
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Select From History",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colors.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search past logs...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (filteredHistory.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isBlank()) "No food logs found in history." else "No matches found.",
                            color = MaterialTheme.colors.onSurface.copy(alpha = 0.5f)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredHistory) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onItemSelected(entry) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        entry.food.effectiveDisplayName(),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "${formatQuantity(entry.entry.quantity, entry.entry.quantityType)} • ${entry.entry.calories} kcal",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f)
                                    )
                                }
                            }
                            Divider(color = MaterialTheme.colors.onSurface.copy(alpha = 0.05f))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}

private fun formatTime(hour: Int, minute: Int): String {
    val calendar = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
    }
    val sdf = SimpleDateFormat("hh:mm a", Locale.getDefault())
    return sdf.format(calendar.time)
}

private fun formatQuantity(quantity: Double, type: QuantityType): String {
    val value = if (quantity % 1.0 == 0.0) quantity.toInt().toString() else "%.1f".format(quantity)
    return "$value ${type.name.lowercase()}"
}

private fun getDaysOfWeekString(daysOfWeek: Int): String {
    if (daysOfWeek == 127) return "Every day"
    if (daysOfWeek == 31) return "Weekdays"
    if (daysOfWeek == 96) return "Weekends"
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val selected = mutableListOf<String>()
    for (i in 0 until 7) {
        if ((daysOfWeek and (1 shl i)) != 0) {
            selected.add(days[i])
        }
    }
    return if (selected.isEmpty()) "None" else selected.joinToString(", ")
}

private fun formatDateRange(start: Long, end: Long): String {
    val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    return "${sdf.format(Date(start))} - ${sdf.format(Date(end))}"
}

@Composable
fun <T> LiveData<T>.observeAsState(initial: T): State<T> {
    val state = remember { mutableStateOf(initial) }
    DisposableEffect(this) {
        val observer = Observer<T> { state.value = it }
        observeForever(observer)
        onDispose {
            removeObserver(observer)
        }
    }
    return state
}
