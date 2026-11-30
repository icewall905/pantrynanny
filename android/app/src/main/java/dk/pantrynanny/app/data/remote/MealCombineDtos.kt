package dk.pantrynanny.app.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Meal plan "complete recipe": several recipes of one meal combined into one cooking plan by the
// AI (POST api/meal-plan/combine). Unknown fields are ignored.

@Serializable
data class CombinedIngredientDto(
    val name: String,
    val amount: Double? = null,
    val unit: String? = null,
    val dish: String = "",
)

@Serializable
data class CombinedStepDto(
    @SerialName("at_min") val atMin: Int = 0,
    @SerialName("duration_min") val durationMin: Int = 0,
    val step: String,
    /** A dish title, or "all" for shared work. */
    val dish: String = "all",
)

@Serializable
data class MealCombinedDto(
    val day: String,
    val slot: String,
    val title: String,
    @SerialName("total_minutes") val totalMinutes: Int = 0,
    val dishes: List<String> = emptyList(),
    val ingredients: List<CombinedIngredientDto> = emptyList(),
    val timeline: List<CombinedStepDto> = emptyList(),
    val tips: List<String> = emptyList(),
    val model: String? = null,
    val cached: Boolean = false,
)
