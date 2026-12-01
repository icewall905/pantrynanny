package dk.pantrynanny.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.local.CategoryEntity
import dk.pantrynanny.app.data.local.LocationEntity
import dk.pantrynanny.app.data.local.ProductWithQty
import dk.pantrynanny.app.domain.QuantityMath

/** Raw form fields; parsing and validation happen in the caller. [count] is null when the form has no count field or the user left it untouched. */
data class ProductEditValues(
    val name: String,
    val brand: String,
    val categoryId: String?,
    val minStock: String,
    val locationId: String?,
    val piecesPerPackage: String,
    val count: String? = null,
)

/** Pieces per package typed in the form: blank = none (1). Null result = not a valid number. */
fun parsePieces(text: String): Result<Double?> {
    val t = text.trim().replace(',', '.')
    if (t.isEmpty()) return Result.success(null)
    val v = t.toDoubleOrNull()
    return if (v != null && v > 0 && v.isFinite()) Result.success(v) else Result.failure(IllegalArgumentException(text))
}

/** The pieces value changed ("null" counts as 1). */
fun piecesChanged(old: Double?, new: Double?): Boolean = (old ?: 1.0) != (new ?: 1.0)

/**
 * Product edit form shared by the product screen and the inventory edit sheet. When "Stk. pr. pakke" changes
 * on a product with stock, asks whether to convert the current stock; [onSave] gets that answer.
 */
@Composable
fun ProductEditForm(
    key: String,
    item: ProductWithQty,
    categories: List<CategoryEntity>,
    locations: List<LocationEntity>,
    onCancel: () -> Unit,
    showCount: Boolean = false,
    onSave: (ProductEditValues, convertStock: Boolean) -> Unit,
) {
    val p = item.product
    // An unknown product still carries the server placeholder name ("Ukendt vare <barcode>"): start empty.
    var name by remember(key) { mutableStateOf(if (p.status == "unknown") "" else p.name) }
    var brand by remember(key) { mutableStateOf(p.brand ?: "") }
    var minStock by remember(key) { mutableStateOf(p.minStock?.let { QuantityMath.format(it) } ?: "") }
    var pieces by remember(key) { mutableStateOf(p.piecesPerPackage?.let { QuantityMath.format(it) } ?: "") }
    val initialCount = remember(key) { QuantityMath.format(maxOf(item.displayQuantity, 0.0)) }
    var count by remember(key) { mutableStateOf(initialCount) }
    var categoryId by remember(key) { mutableStateOf(p.categoryId) }
    var locationId by remember(key) { mutableStateOf(p.defaultLocationId) }
    var askConvert by remember(key) { mutableStateOf(false) }
    val none = stringResource(R.string.none)

    fun values() = ProductEditValues(name, brand, categoryId, minStock, locationId, pieces, if (showCount && count != initialCount) count else null)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name, onValueChange = { name = it }, singleLine = true,
            label = { Text(stringResource(R.string.field_name)) }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = brand, onValueChange = { brand = it }, singleLine = true,
            label = { Text(stringResource(R.string.field_brand)) }, modifier = Modifier.fillMaxWidth(),
        )
        if (showCount) {
            OutlinedTextField(
                value = count, onValueChange = { count = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text(stringResource(R.string.field_count)) }, modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(stringResource(R.string.field_category))
        Dropdown(
            options = listOf<Pair<String?, String>>(null to none) + categories.map { it.id to it.name },
            selectedId = categoryId,
            onSelect = { categoryId = it },
        )
        OutlinedTextField(
            value = minStock, onValueChange = { minStock = it }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.field_min_stock)) }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pieces, onValueChange = { pieces = it }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.field_pieces_per_package)) }, modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.field_default_location))
        Dropdown(
            options = listOf<Pair<String?, String>>(null to none) + locations.map { it.id to it.name },
            selectedId = locationId,
            onSelect = { locationId = it },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val parsed = parsePieces(pieces).getOrNull()
                val changed = parsePieces(pieces).isSuccess && piecesChanged(p.piecesPerPackage, parsed)
                if (changed && item.displayQuantity > QuantityMath.EPSILON) askConvert = true else onSave(values(), false)
            }) { Text(stringResource(R.string.save)) }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }

    if (askConvert) {
        AlertDialog(
            onDismissRequest = { askConvert = false },
            title = { Text(stringResource(R.string.convert_stock_title)) },
            text = { Text(stringResource(R.string.convert_stock_body)) },
            confirmButton = {
                TextButton(onClick = { askConvert = false; onSave(values(), true) }) { Text(stringResource(R.string.convert_stock_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askConvert = false; onSave(values(), false) }) { Text(stringResource(R.string.convert_stock_no)) }
            },
        )
    }
}
