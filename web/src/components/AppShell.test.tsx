import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, screen, within } from '@testing-library/react'
import { ME, mockFetch, renderApp } from '../test/utils'
import { setQuickBar } from '../lib/navItems'

vi.mock('../auth/AuthProvider', () => ({ useAuth: () => ({ me: ME, isAdmin: false }) }))
vi.mock('../offline', () => ({ useSyncStatus: () => ({ lastSyncAt: null, online: true, pending: 0, syncing: false }) }))
vi.mock('./SyncPill', () => ({ SyncPill: () => null }))

import AppShell from './AppShell'

beforeEach(() => {
  localStorage.clear()
  mockFetch({
    'GET /dashboard': { shopping_open_count: 5, unknown_count: 2 },
    'GET /ai/status': { enabled: false, reachable: false, model: null },
  })
})

const barLinks = () =>
  within(screen.getByTestId('quick-bar'))
    .getAllByRole('link')
    .map((a) => a.getAttribute('aria-label') ?? a.textContent?.replace(/\d+/g, ''))

describe('AppShell quick bar', () => {
  it('shows the default items around Scan, with the shopping badge', async () => {
    renderApp(<AppShell />)
    expect(barLinks()).toEqual(['Lager', 'Indkøb', 'Scan varer', 'Tilbud', 'Opskrifter'])
    expect(await within(screen.getByTestId('quick-bar')).findByText('5')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Mere' })).toBeInTheDocument()
  })

  it('follows the configured items and order', () => {
    setQuickBar(['stats', 'home'])
    renderApp(<AppShell />)
    expect(barLinks()).toEqual(['Statistik', 'Scan varer', 'Hjem'])
    act(() => setQuickBar(['plan', 'activity', 'shopping']))
    expect(barLinks()).toEqual(['Madplan', 'Aktivitet', 'Scan varer', 'Indkøb'])
  })

  it('dots Mere when a page in the sheet has a badge', async () => {
    mockFetch({ 'GET /dashboard': { shopping_open_count: 5, unknown_count: 0 }, 'GET /ai/status': { enabled: false } })
    setQuickBar(['home', 'stats'])
    renderApp(<AppShell />)
    expect(await screen.findByTestId('more-dot')).toBeInTheDocument()
  })

  it('links Tilbud in the sidebar right after Indkøb', () => {
    renderApp(<AppShell />)
    const side = screen.getAllByRole('navigation', { name: 'Hovedmenu' })[0]
    const names = within(side).getAllByRole('link').map((a) => a.textContent?.replace(/\d+/g, ''))
    expect(names.indexOf('Tilbud')).toBe(names.indexOf('Indkøb') + 1)
  })
})
