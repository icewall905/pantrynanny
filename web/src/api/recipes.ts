import type { ISODate, ISODateTime, UUID } from './types'
import { post } from './client'

export type Course = 'breakfast' | 'lunch' | 'dinner' | 'side' | 'dessert' | 'baking' | 'drink' | 'snack' | 'condiment'
export const COURSES: Course[] = ['breakfast', 'lunch', 'dinner', 'side', 'dessert', 'baking', 'drink', 'snack', 'condiment']

export interface Ingredient {
  id: UUID
  position: number
  raw: string
  name: string
  quantity: number | null
  unit: string | null
  note: string | null
  optional: boolean
  product_id: UUID | null
}
export interface Recipe {
  id: UUID
  version: number
  title: string
  description: string | null
  servings: number
  prep_min: number | null
  cook_min: number | null
  instructions: string[]
  tags: string[]
  /** free-form categories, e.g. from a Mealie import */
  categories?: string[]
  source_url: string | null
  source_name: string | null
  image_url: string | null
  ingredients: Ingredient[]
  /** stored course, or the server's guess for older recipes */
  course?: Course | null
  /** prep_min + cook_min (null when neither is known) */
  minutes?: number | null
  created_at: ISODateTime
  updated_at: ISODateTime
}
export type IngredientStatus = 'have' | 'low' | 'missing' | 'swap' | 'staple' | 'optional'
export interface IngredientAvailability {
  ingredient: Ingredient
  status: IngredientStatus
  product: { id: UUID; name: string; total_quantity: number; stock_unit: string; image_url: string | null; next_expiry: ISODate | null } | null
  linked: boolean
  need: number | null
  enough: boolean | null
  expiring: boolean
  /** status 'swap': not in the house, but this in-stock product can stand in */
  substitute?: { id: UUID; name: string; total_quantity: number; stock_unit: string; image_url: string | null; next_expiry: ISODate | null } | null
}
export interface Availability {
  recipe_id: UUID
  servings: number
  have: number
  missing: number
  required: number
  /** required lines covered only by a stand-in product */
  swaps?: number
  coverage: number
  uses_expiring: string[]
  items: IngredientAvailability[]
}
export interface RecipeSummary {
  recipe: Recipe
  availability: Availability
}
export interface RecipeDraft {
  title: string
  description: string | null
  servings: number | null
  prep_min: number | null
  cook_min: number | null
  ingredients: string[]
  instructions: string[]
  tags: string[]
  image_url: string | null
  source_url: string
  source_name: string | null
  course?: Course | null
}
export interface RecipeInput {
  title: string
  description: string | null
  servings: number
  prep_min: number | null
  cook_min: number | null
  instructions: string[]
  tags: string[]
  source_url: string | null
  source_name: string | null
  image_url: string | null
  /** left out = kept on update; null = let the server work it out */
  course?: Course | null
  ingredients: { raw: string; product_id?: UUID | null }[]
}
export interface ParsedLine {
  raw: string
  name: string
  quantity: number | null
  unit: string | null
  note: string | null
  optional: boolean
}
export type Slot = 'breakfast' | 'lunch' | 'dinner' | 'snack'
export interface Meal {
  id: UUID
  day: ISODate
  slot: Slot
  recipe_id: UUID | null
  recipe_title: string | null
  title: string | null
  servings: number | null
  note: string | null
  cooked_at: ISODateTime | null
  missing: number | null
  missing_items?: string[] | null
}

export const totalMinutes = (r: Pick<Recipe, 'prep_min' | 'cook_min'>) => (r.prep_min ?? 0) + (r.cook_min ?? 0)

/** Meal plan "complete recipe": the recipes of one meal combined into one cooking plan (AI). */
export interface CombinedMeal {
  day: ISODate
  slot: Slot
  title: string
  total_minutes: number
  dishes: string[]
  ingredients: { name: string; amount: number | null; unit: string | null; dish: string }[]
  /** `dish` is a dish title, or "all" for shared work. */
  timeline: { at_min: number; duration_min: number; step: string; dish: string }[]
  tips: string[]
  model: string | null
  cached: boolean
}

export const combineMeal = (body: { day: ISODate; slot: Slot; refresh?: boolean; locale: 'da' | 'en' }) =>
  post<CombinedMeal>('/meal-plan/combine', body, { timeoutMs: 240_000 })
