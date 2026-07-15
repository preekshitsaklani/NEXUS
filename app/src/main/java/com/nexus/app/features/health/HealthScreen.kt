package com.nexus.app.features.health

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nexus.app.data.db.ExerciseLogEntity
import com.nexus.app.data.db.FoodLogEntity
import com.nexus.app.data.db.HealthProfileEntity
import com.nexus.app.data.db.WaterLogEntity
import org.json.JSONObject

@Composable
fun HealthScreen(
    healthProfile: HealthProfileEntity?,
    tdeeResultJson: String?,
    foodLog: List<FoodLogEntity>,
    exerciseLog: List<ExerciseLogEntity>,
    waterLog: List<WaterLogEntity>,
    isProcessing: Boolean,
    healthError: String?,
    onSaveProfile: (Float, Float, Int, Boolean, String, String) -> Unit,
    onLogFood: (String, String) -> Unit,
    onLogExercises: (String) -> Unit,
    onLogWater: (Int) -> Unit,
    onDeleteFood: (FoodLogEntity) -> Unit,
    onDeleteExercise: (ExerciseLogEntity) -> Unit,
    onDeleteWater: (WaterLogEntity) -> Unit,
    onClearError: () -> Unit,
) {
    var activeTab by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            "Health & Fitness",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )

        if (healthError != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        healthError,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    TextButton(onClick = onClearError) { Text("Dismiss") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        TabRow(selectedTabIndex = activeTab) {
            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }) { Text("Dashboard", Modifier.padding(12.dp)) }
            Tab(selected = activeTab == 1, onClick = { activeTab = 1 }) { Text("Log Food", Modifier.padding(12.dp)) }
            Tab(selected = activeTab == 2, onClick = { activeTab = 2 }) { Text("Exercise", Modifier.padding(12.dp)) }
            Tab(selected = activeTab == 3, onClick = { activeTab = 3 }) { Text("Profile", Modifier.padding(12.dp)) }
        }

        when (activeTab) {
            0 -> DashboardTab(
                healthProfile = healthProfile,
                tdeeResultJson = tdeeResultJson,
                foodLog = foodLog,
                exerciseLog = exerciseLog,
                waterLog = waterLog,
                isProcessing = isProcessing,
                onLogWater = onLogWater,
                onDeleteWater = onDeleteWater,
            )
            1 -> FoodLogTab(
                foodLog = foodLog,
                isProcessing = isProcessing,
                onLogFood = onLogFood,
                onDelete = onDeleteFood,
            )
            2 -> ExerciseTab(
                exerciseLog = exerciseLog,
                isProcessing = isProcessing,
                onLogExercises = onLogExercises,
                onDelete = onDeleteExercise,
            )
            3 -> ProfileTab(
                profile = healthProfile,
                onSave = onSaveProfile,
            )
        }
    }
}

@Composable
private fun DashboardTab(
    healthProfile: HealthProfileEntity?,
    tdeeResultJson: String?,
    foodLog: List<FoodLogEntity>,
    exerciseLog: List<ExerciseLogEntity>,
    waterLog: List<WaterLogEntity>,
    isProcessing: Boolean,
    onLogWater: (Int) -> Unit,
    onDeleteWater: (WaterLogEntity) -> Unit,
) {
    val tdee = remember(tdeeResultJson) {
        runCatching { tdeeResultJson?.let { JSONObject(it) } }.getOrNull()
    }
    val macros = remember(tdee) { runCatching { tdee?.getJSONObject("macros") }.getOrNull() }
    val targetCal = tdee?.optInt("target_calories", 0) ?: 0
    val targetProtein = macros?.optInt("protein_g", 0) ?: 0
    val targetCarbs = macros?.optInt("carbs_g", 0) ?: 0
    val targetFat = macros?.optInt("fat_g", 0) ?: 0
    val targetWater = tdee?.getJSONObject("micros")?.optInt("water_ml", 2500) ?: 2500

    val consumedCal = foodLog.sumOf { it.totalCalories }
    val consumedProtein = foodLog.sumOf { it.totalProteinG.toDouble() }.toFloat()
    val consumedCarbs = foodLog.sumOf { it.totalCarbsG.toDouble() }.toFloat()
    val consumedFat = foodLog.sumOf { it.totalFatG.toDouble() }.toFloat()
    val burnedCal = exerciseLog.sumOf { it.totalCaloriesBurned }
    val waterMl = waterLog.sumOf { it.amountMl }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (healthProfile == null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Text(
                        "Set up your profile first to see your daily targets.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            return@LazyColumn
        }

        item {
            CalorieCard(
                targetCal = targetCal,
                consumed = consumedCal,
                burned = burnedCal,
                isLoading = isProcessing
            )
        }

        item {
            MacroProgressCard(
                proteinConsumed = consumedProtein, proteinTarget = targetProtein,
                carbsConsumed = consumedCarbs, carbsTarget = targetCarbs,
                fatConsumed = consumedFat, fatTarget = targetFat,
            )
        }

        item {
            WaterCard(
                consumed = waterMl,
                target = targetWater,
                onAdd = onLogWater,
                onDelete = onDeleteWater,
                entries = waterLog,
            )
        }
    }
}

@Composable
private fun CalorieCard(
    targetCal: Int,
    consumed: Int,
    burned: Int,
    isLoading: Boolean,
) {
    val net = consumed - burned
    val progress = if (targetCal > 0) (net.toFloat() / targetCal.toFloat()).coerceIn(0f, 1f) else 0f

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Calories", style = MaterialTheme.typography.titleMedium)
            if (isLoading) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Eaten: $consumed", style = MaterialTheme.typography.bodySmall)
                    Text("Burned: $burned", style = MaterialTheme.typography.bodySmall)
                    Text("Target: $targetCal", style = MaterialTheme.typography.bodySmall)
                }
                val remaining = targetCal - net
                Text(
                    if (remaining >= 0) "$remaining kcal remaining" else "${-remaining} kcal over",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (remaining >= 0)
                        MaterialTheme.colorScheme.primary
                    else
                        MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun MacroProgressCard(
    proteinConsumed: Float, proteinTarget: Int,
    carbsConsumed: Float, carbsTarget: Int,
    fatConsumed: Float, fatTarget: Int,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Macros", style = MaterialTheme.typography.titleMedium)
            MacroRow("Protein", proteinConsumed, proteinTarget, "g")
            MacroRow("Carbs", carbsConsumed, carbsTarget, "g")
            MacroRow("Fat", fatConsumed, fatTarget, "g")
        }
    }
}

@Composable
private fun MacroRow(label: String, consumed: Float, target: Int, unit: String) {
    val progress = if (target > 0) (consumed / target.toFloat()).coerceIn(0f, 1f) else 0f
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("${consumed.toInt()} / $target $unit", style = MaterialTheme.typography.bodySmall)
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun WaterCard(
    consumed: Int,
    target: Int,
    entries: List<WaterLogEntity>,
    onAdd: (Int) -> Unit,
    onDelete: (WaterLogEntity) -> Unit,
) {
    val progress = if (target > 0) (consumed.toFloat() / target.toFloat()).coerceIn(0f, 1f) else 0f
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Hydration", style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Text(
                "$consumed / $target ml",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(250, 500, 750).forEach { ml ->
                    OutlinedButton(
                        onClick = { onAdd(ml) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("+${ml}ml", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (entries.isNotEmpty()) {
                entries.takeLast(5).forEach { entry ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${entry.amountMl} ml",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onDelete(entry) },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Default.Delete, "Remove",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoodLogTab(
    foodLog: List<FoodLogEntity>,
    isProcessing: Boolean,
    onLogFood: (String, String) -> Unit,
    onDelete: (FoodLogEntity) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var selectedMeal by remember { mutableStateOf("lunch") }
    val meals = listOf("breakfast", "lunch", "dinner", "snack")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Describe what you ate (voice or text):",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("e.g. 200g rice, 150g chicken breast, 2 eggs") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (input.isNotBlank()) {
                        onLogFood(input, selectedMeal)
                        input = ""
                    }
                })
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                meals.forEach { meal ->
                    FilterChip(
                        selected = selectedMeal == meal,
                        onClick = { selectedMeal = meal },
                        label = { Text(meal.replaceFirstChar { it.uppercase() }) }
                    )
                }
            }
        }

        item {
            Button(
                onClick = {
                    if (input.isNotBlank()) {
                        onLogFood(input, selectedMeal)
                        input = ""
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = input.isNotBlank() && !isProcessing
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Log Meal")
            }
        }

        if (foodLog.isNotEmpty()) {
            item {
                HorizontalDivider()
                Text(
                    "Today's Meals",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(foodLog, key = { it.id }) { entry ->
                FoodLogRow(entry = entry, onDelete = { onDelete(entry) })
            }
        }
    }
}

@Composable
private fun FoodLogRow(entry: FoodLogEntity, onDelete: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    entry.rawInput.take(60),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "${entry.totalCalories} kcal · P ${entry.totalProteinG.toInt()}g · C ${entry.totalCarbsG.toInt()}g · F ${entry.totalFatG.toInt()}g",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (entry.mealLabel.isNotBlank()) {
                    Text(
                        entry.mealLabel.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Default.Delete, "Delete",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun ExerciseTab(
    exerciseLog: List<ExerciseLogEntity>,
    isProcessing: Boolean,
    onLogExercises: (String) -> Unit,
    onDelete: (ExerciseLogEntity) -> Unit,
) {
    var exerciseName by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("") }
    var intensity by remember { mutableStateOf("medium") }
    val intensities = listOf("low", "medium", "high")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Log Exercise",
                style = MaterialTheme.typography.titleMedium
            )
        }

        item {
            OutlinedTextField(
                value = exerciseName,
                onValueChange = { exerciseName = it },
                label = { Text("Exercise name") },
                placeholder = { Text("e.g. weight training, running, football") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }

        item {
            OutlinedTextField(
                value = duration,
                onValueChange = { duration = it },
                label = { Text("Duration (minutes)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }

        item {
            Text("Intensity", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                intensities.forEach { i ->
                    FilterChip(
                        selected = intensity == i,
                        onClick = { intensity = i },
                        label = { Text(i.replaceFirstChar { it.uppercase() }) }
                    )
                }
            }
        }

        item {
            Button(
                onClick = {
                    val durationMins = duration.toIntOrNull() ?: 0
                    if (exerciseName.isNotBlank() && durationMins > 0) {
                        val json = org.json.JSONArray().apply {
                            put(org.json.JSONObject().apply {
                                put("name", exerciseName)
                                put("duration_minutes", durationMins)
                                put("intensity", intensity)
                            })
                        }.toString()
                        onLogExercises(json)
                        exerciseName = ""
                        duration = ""
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = exerciseName.isNotBlank() && duration.isNotBlank() && !isProcessing
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Log Exercise")
            }
        }

        if (exerciseLog.isNotEmpty()) {
            item {
                HorizontalDivider()
                Text("Today's Exercises", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            }
            items(exerciseLog, key = { it.id }) { entry ->
                ExerciseLogRow(entry = entry, onDelete = { onDelete(entry) })
            }
        }
    }
}

@Composable
private fun ExerciseLogRow(entry: ExerciseLogEntity, onDelete: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val exercises = runCatching {
                    val arr = org.json.JSONArray(entry.exercisesJson)
                    (0 until arr.length()).joinToString(", ") { i ->
                        val obj = arr.getJSONObject(i)
                        "${obj.optString("name")} (${obj.optInt("duration_minutes")} min)"
                    }
                }.getOrDefault("Activity")
                Text(exercises, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text("${entry.totalCaloriesBurned} kcal burned", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, "Delete", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ProfileTab(
    profile: HealthProfileEntity?,
    onSave: (Float, Float, Int, Boolean, String, String) -> Unit,
) {
    var weight by remember(profile) { mutableStateOf(profile?.weightKg?.toString() ?: "") }
    var height by remember(profile) { mutableStateOf(profile?.heightCm?.toString() ?: "") }
    var age by remember(profile) { mutableStateOf(profile?.age?.toString() ?: "") }
    var isMale by remember(profile) { mutableStateOf(profile?.isMale ?: true) }
    var activityLevel by remember(profile) { mutableStateOf(profile?.activityLevel ?: "moderate") }
    var goal by remember(profile) { mutableStateOf(profile?.goal ?: "maintain") }

    val activityLevels = listOf("sedentary", "light", "moderate", "active", "very_active")
    val goals = listOf("cut", "maintain", "bulk")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedTextField(
                value = weight,
                onValueChange = { weight = it },
                label = { Text("Weight (kg)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }

        item {
            OutlinedTextField(
                value = height,
                onValueChange = { height = it },
                label = { Text("Height (cm)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }

        item {
            OutlinedTextField(
                value = age,
                onValueChange = { age = it },
                label = { Text("Age") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }

        item {
            Text("Sex", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = isMale, onClick = { isMale = true }, label = { Text("Male") })
                FilterChip(selected = !isMale, onClick = { isMale = false }, label = { Text("Female") })
            }
        }

        item {
            Text("Activity Level", style = MaterialTheme.typography.labelMedium)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                activityLevels.forEach { level ->
                    FilterChip(
                        selected = activityLevel == level,
                        onClick = { activityLevel = level },
                        label = { Text(level.replace("_", " ").replaceFirstChar { it.uppercase() }) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            Text("Goal", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                goals.forEach { g ->
                    FilterChip(
                        selected = goal == g,
                        onClick = { goal = g },
                        label = { Text(g.replaceFirstChar { it.uppercase() }) }
                    )
                }
            }
        }

        item {
            Button(
                onClick = {
                    val w = weight.toFloatOrNull() ?: return@Button
                    val h = height.toFloatOrNull() ?: return@Button
                    val a = age.toIntOrNull() ?: return@Button
                    onSave(w, h, a, isMale, activityLevel, goal)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = weight.isNotBlank() && height.isNotBlank() && age.isNotBlank()
            ) {
                Text("Save Profile & Recalculate Targets")
            }
        }

        if (profile != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Current Profile", style = MaterialTheme.typography.labelMedium)
                        Text("${profile.weightKg} kg · ${profile.heightCm} cm · ${profile.age} yo", style = MaterialTheme.typography.bodySmall)
                        Text("${if (profile.isMale) "Male" else "Female"} · ${profile.activityLevel} · Goal: ${profile.goal}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
