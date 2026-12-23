package com.example.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CustomFuelType
import com.example.data.FuelTypeCatalog
import com.example.data.FuelTypeOption
import java.util.Locale

/**
 * Dropdown selector showing built-in and Owner-added custom fuel types with unit labels.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FuelTypeDropdown(
    selectedFuelType: String,
    options: List<FuelTypeOption>,
    onFuelTypeSelected: (FuelTypeOption) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Fuel Type *"
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedUnit = FuelTypeCatalog.unitFor(
        fuelType = selectedFuelType,
        explicitUnit = options.firstOrNull { it.name.equals(selectedFuelType, ignoreCase = true) }?.unit
    )

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = "$selectedFuelType (${FuelTypeCatalog.unitLabel(selectedUnit)})",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            leadingIcon = { Icon(Icons.Filled.LocalGasStation, contentDescription = null) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                .testTag("fuel_type_dropdown")
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(option.name)
                            Text(
                                text = FuelTypeCatalog.unitLabel(option.unit),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    onClick = {
                        onFuelTypeSelected(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * Compact badge displaying a fuel type name (e.g. Diesel, CNG, Electric (kWh)).
 */
@Composable
fun FuelTypeBadge(
    fuelType: String,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when {
        fuelType.equals("Diesel", ignoreCase = true) -> Color(0xFFFFF3E0) to Color(0xFFE65100)
        fuelType.equals("Petrol", ignoreCase = true) -> Color(0xFFFFEBEE) to Color(0xFFC62828)
        fuelType.equals("CNG", ignoreCase = true) -> Color(0xFFE8F5E9) to Color(0xFF2E7D32)
        fuelType.equals("LPG", ignoreCase = true) -> Color(0xFFE0F7FA) to Color(0xFF00695C)
        fuelType.contains("Electric", ignoreCase = true) -> Color(0xFFE3F2FD) to Color(0xFF1565C0)
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = bg
    ) {
        Text(
            text = fuelType,
            color = fg,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}

/**
 * Displays unit-safe combined totals (spend, refills, distance) plus a breakdown row per fuel type
 * so incompatible units (L, kg, kWh, units) are never summed together.
 */
@Composable
fun FuelBreakdownSection(
    summaries: List<FuelTypeSummary>,
    totalSpend: Double,
    totalRefills: Int,
    totalDistance: Double,
    title: String = "Breakdown by Fuel Type",
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )

            // Combined unit-safe summary strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Combined Spend",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "₹${String.format(Locale.US, "%,.0f", totalSpend)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Refills",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "$totalRefills",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(
                        "Distance",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${String.format(Locale.US, "%,.0f", totalDistance)} KM",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            if (summaries.isEmpty()) {
                HorizontalDivider()
                Text(
                    "No fuel entries recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                HorizontalDivider()
                summaries.forEach { summary ->
                    val effLabel = FuelTypeCatalog.efficiencyLabel(summary.unit)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.3f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FuelTypeBadge(fuelType = summary.fuelType)
                                Text(
                                    "${summary.refillCount} ${if (summary.refillCount == 1) "entry" else "entries"}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "Qty: ${String.format(Locale.US, "%,.1f", summary.totalQuantity)} ${summary.unit} • Avg ₹${String.format(Locale.US, "%.2f", summary.avgRate)}/${summary.unit}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text(
                                "₹${String.format(Locale.US, "%,.1f", summary.totalCost)}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                if (summary.avgEfficiency > 0) {
                                    "${String.format(Locale.US, "%.2f", summary.avgEfficiency)} $effLabel"
                                } else {
                                    "Eff: N/A"
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dialog letting the Owner view built-in fuel types, add custom fuel types, and remove custom ones.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManageFuelTypesDialog(
    customFuelTypes: List<CustomFuelType>,
    onAddFuelType: (name: String, unit: String, onComplete: (String?) -> Unit) -> Unit,
    onDeleteFuelType: (CustomFuelType, onComplete: (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var newName by remember { mutableStateOf("") }
    var selectedUnit by remember { mutableStateOf(FuelTypeCatalog.UNIT_LITRES) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("Manage Fuel Types") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Built-in Fuel Types",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FuelTypeCatalog.BUILT_IN.forEach { option ->
                        AssistChip(
                            onClick = {},
                            enabled = false,
                            label = { Text("${option.name} (${option.unit})", fontSize = 11.sp) }
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    "Add Custom Fuel Type",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = {
                        newName = it
                        errorMessage = null
                    },
                    label = { Text("Fuel Name (e.g. Biodiesel, LNG)") },
                    singleLine = true,
                    enabled = !isBusy,
                    isError = errorMessage != null,
                    supportingText = errorMessage?.let { { Text(it) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_fuel_name_input")
                )

                Text("Unit", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FuelTypeCatalog.AVAILABLE_UNITS.forEach { unit ->
                        FilterChip(
                            selected = selectedUnit == unit,
                            onClick = { if (!isBusy) selectedUnit = unit },
                            label = { Text(FuelTypeCatalog.unitLabel(unit)) }
                        )
                    }
                }

                Button(
                    onClick = {
                        errorMessage = null
                        isBusy = true
                        onAddFuelType(newName, selectedUnit) { err ->
                            isBusy = false
                            if (err != null) {
                                errorMessage = err
                            } else {
                                newName = ""
                                Toast.makeText(context, "Custom fuel type added!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = !isBusy && newName.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_custom_fuel_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isBusy) "Saving..." else "Add Fuel Type")
                }

                if (customFuelTypes.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        "Custom Fuel Types (${customFuelTypes.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    customFuelTypes.forEach { custom ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(custom.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Unit: ${FuelTypeCatalog.unitLabel(custom.unit)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    isBusy = true
                                    onDeleteFuelType(custom) { err ->
                                        isBusy = false
                                        if (err != null) {
                                            errorMessage = err
                                        } else {
                                            Toast.makeText(context, "Removed ${custom.name}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                enabled = !isBusy
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Delete ${custom.name}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Done")
            }
        }
    )
}
