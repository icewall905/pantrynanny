import { describe, expect, it } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockFetch, renderApp } from '../test/utils'
import { todayISO } from '../lib/format'
import MealPlanPage from './MealPlanPage'

const day = todayISO()
const meal = (id: string, slot: string, recipe: string | null) => ({
  id,
  day,
  slot,
  recipe_id: recipe ? `r-${id}` : null,
  recipe_title: recipe,
  title: recipe ? null : 'Rester',
  servings: 4,
  note: null,
  cooked_at: null,
  missing: 0,
  missing_items: [],
})

const combined = {
  day,
  slot: 'dinner',
  title: 'Frikadeller med kartoffelmos',
  total_minutes: 45,
  dishes: ['Frikadeller', 'Kartoffelmos'],
  ingredients: [
    { name: 'hakket svinekød', amount: 500, unit: 'g', dish: 'Frikadeller' },
    { name: 'kartofler', amount: 1, unit: 'kg', dish: 'Kartoffelmos' },
  ],
  timeline: [
    { at_min: 0, duration_min: 5, step: 'Hak alle løg', dish: 'all' },
    { at_min: 15, duration_min: 25, step: 'Steg frikadellerne', dish: 'Frikadeller' },
  ],
  tips: ['Hold frikadellerne varme i ovnen'],
  model: 'm',
  cached: false,
}

describe('MealPlanPage complete recipe', () => {
  it('shows the button only for a meal with two recipes and opens the combined plan', async () => {
    const user = userEvent.setup()
    const calls = mockFetch({
      'GET /meal-plan': [meal('1', 'dinner', 'Frikadeller'), meal('2', 'dinner', 'Kartoffelmos'), meal('3', 'lunch', 'Suppe'), meal('4', 'lunch', null)],
      'POST /meal-plan/combine': combined,
    })
    renderApp(<MealPlanPage />)
    const buttons = await screen.findAllByTestId('plan-combine')
    expect(buttons).toHaveLength(1)
    expect(within(await screen.findByTestId('plan-slot-dinner')).getByTestId('plan-combine')).toBeInTheDocument()
    await user.click(buttons[0])
    const view = await screen.findByTestId('plan-combined')
    expect(within(view).getByText('Hak alle løg')).toBeInTheDocument()
    expect(within(view).getByText('15 min')).toBeInTheDocument()
    expect(within(view).getByText('Hold frikadellerne varme i ovnen')).toBeInTheDocument()
    expect(calls.find((c) => c.path === '/meal-plan/combine')!.body).toEqual({ day, slot: 'dinner', locale: 'da' })

    await user.click(screen.getByTestId('plan-combine-regenerate'))
    await screen.findByTestId('plan-combined')
    expect(calls.filter((c) => c.path === '/meal-plan/combine').at(-1)!.body).toEqual({ day, slot: 'dinner', locale: 'da', refresh: true })
  })
})
