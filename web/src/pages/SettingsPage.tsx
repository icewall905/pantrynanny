import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ChevronDown, ChevronUp, Download, LogOut, PanelBottom, RotateCcw, Sparkles } from 'lucide-react'
import { useAuth } from '../auth/AuthProvider'
import { setLocale } from '../i18n'
import { Button, Card, Chip, IconButton, PageHeader } from '../components/ui'
import { useAiStatus } from '../api/queries'
import { ANDROID_APK_URL, useAndroidApp } from '../lib/androidApp'
import { cn, formatDate } from '../lib/format'
import {
  navItem,
  QUICK_BAR_CANDIDATES,
  QUICK_BAR_MAX,
  QUICK_BAR_MIN,
  setQuickBar,
  useQuickBar,
  type NavKey,
} from '../lib/navItems'
import { getTheme, setTheme, type Theme } from '../lib/theme'
import ScannerSettingsCard from './ScannerSettingsCard'

export default function SettingsPage() {
  const { t, i18n } = useTranslation()
  const { me, logout, isAdmin } = useAuth()
  const lang = i18n.language.startsWith('en') ? 'en' : 'da'
  const [theme, setThemeState] = useState<Theme>(getTheme)
  const pickTheme = (th: Theme) => {
    setTheme(th)
    setThemeState(th)
  }
  const apk = useAndroidApp()
  return (
    <>
      <PageHeader title={t('nav.settings')} />
      <div className="space-y-4">
        <Card>
          <h2 className="mb-1 text-lg font-bold">{t('settings.language')}</h2>
          <p className="mb-3 text-sm text-ink-500">{t('settings.languageHint')}</p>
          <div className="flex gap-2">
            <Chip active={lang === 'da'} onClick={() => setLocale('da')}>Dansk</Chip>
            <Chip active={lang === 'en'} onClick={() => setLocale('en')}>English</Chip>
          </div>
        </Card>
        <Card>
          <h2 className="mb-1 text-lg font-bold">{t('settings.theme')}</h2>
          <p className="mb-3 text-sm text-ink-500">{t('settings.themeHint')}</p>
          <div className="flex gap-2">
            <Chip active={theme === 'dark'} onClick={() => pickTheme('dark')}>{t('settings.dark')}</Chip>
            <Chip active={theme === 'light'} onClick={() => pickTheme('light')}>{t('settings.light')}</Chip>
          </div>
        </Card>
        <QuickBarCard />
        <Card>
          <h2 className="mb-1 text-lg font-bold">{t('settings.android')}</h2>
          <p className="mb-3 text-sm text-ink-500">{t('settings.androidHint')}</p>
          {apk.data ? (
            <>
              <a
                href={ANDROID_APK_URL}
                download="pantrynanny.apk"
                className="inline-flex min-h-11 items-center gap-2 rounded-xl bg-leaf-600 px-4 text-sm font-semibold text-white hover:bg-leaf-800"
              >
                <Download className="size-4" /> {t('settings.androidDownload')}
              </a>
              <p className="mt-2 text-xs text-ink-500">
                {t('settings.androidVersion', {
                  version: apk.data.version_name,
                  date: formatDate(apk.data.built.slice(0, 10), i18n.language),
                  size: (apk.data.size / 1024 / 1024).toFixed(1),
                })}
              </p>
              <p className="mt-1 text-xs text-ink-500">{t('settings.androidInstallHint')}</p>
            </>
          ) : (
            !apk.isLoading && <p className="text-sm text-ink-500">{t('settings.androidNone')}</p>
          )}
        </Card>
        <ScannerSettingsCard />
        {isAdmin && (
          <Card>
            <h2 className="mb-1 flex items-center gap-2 text-lg font-bold">
              <Sparkles className="size-5 text-leaf-600" /> {t('adminAi.settingsCard')}
            </h2>
            <p className="mb-3 text-sm text-ink-500">{t('adminAi.settingsCardHint')}</p>
            <Link
              to="/admin?tab=ai"
              className="inline-flex min-h-11 items-center rounded-xl bg-surface px-4 text-sm font-semibold ring-1 ring-cream-200 hover:bg-cream-200/70"
            >
              {t('adminAi.open')}
            </Link>
          </Card>
        )}
        <Card>
          <h2 className="mb-1 text-lg font-bold">{t('settings.account')}</h2>
          <p className="mb-3 text-sm text-ink-500">
            {me?.user?.display_name ?? 'Kiosk'} ({me?.user?.username ?? 'kiosk'}) · {me?.household.name}
          </p>
          <div className="flex flex-wrap gap-2">
            <Button onClick={() => void logout()}>
              <LogOut className="size-4" /> {t('settings.logout')}
            </Button>
            {isAdmin && (
              <Link to="/admin" className="inline-flex min-h-11 items-center rounded-xl bg-surface px-4 text-sm font-semibold ring-1 ring-cream-200">
                {t('nav.admin')}
              </Link>
            )}
          </div>
        </Card>
      </div>
    </>
  )
}

/** Per-device choice of the pages in the phone bottom bar (2–4, ordered), around the centre Scan button. */
function QuickBarCard() {
  const { t } = useTranslation()
  const ai = useAiStatus()
  const candidates = QUICK_BAR_CANDIDATES.filter((k) => k !== 'assistant' || ai.isPending || ai.data?.enabled)
  const chosen = useQuickBar(candidates)
  // Chosen pages first, in bar order; the rest after, in menu order.
  const rows: NavKey[] = [...chosen, ...candidates.filter((k) => !chosen.includes(k))]
  const save = (next: NavKey[]) => setQuickBar(next)
  const toggle = (k: NavKey) => {
    if (chosen.includes(k)) {
      if (chosen.length > QUICK_BAR_MIN) save(chosen.filter((x) => x !== k))
    } else if (chosen.length < QUICK_BAR_MAX) save([...chosen, k])
  }
  const move = (i: number, d: -1 | 1) => {
    if (i + d < 0 || i + d >= chosen.length) return
    const next = [...chosen]
    ;[next[i], next[i + d]] = [next[i + d], next[i]]
    save(next)
  }
  return (
    <Card>
      <h2 className="mb-1 flex items-center gap-2 text-lg font-bold">
        <PanelBottom className="size-5 text-leaf-600" /> {t('nav.quickBar.title')}
      </h2>
      <p className="mb-1 text-sm text-ink-500">{t('nav.quickBar.hint')}</p>
      <p className="mb-3 text-xs text-ink-500" aria-live="polite">
        {t('nav.quickBar.count', { count: chosen.length, max: QUICK_BAR_MAX })} · {t('nav.quickBar.limit', { min: QUICK_BAR_MIN, max: QUICK_BAR_MAX })}
      </p>
      <ul aria-label={t('nav.quickBar.list')} className="space-y-1.5">
        {rows.map((k) => {
          const n = navItem(k)
          const Icon = n.icon
          const name = t(n.label)
          const i = chosen.indexOf(k)
          const on = i >= 0
          const disabled = on ? chosen.length <= QUICK_BAR_MIN : chosen.length >= QUICK_BAR_MAX
          return (
            <li
              key={k}
              className={cn(
                'flex min-h-12 items-center gap-2 rounded-full py-1 pl-4 pr-1.5 ring-1 transition-colors',
                on ? 'bg-leaf-100 ring-leaf-600/20' : 'bg-cream-100 ring-cream-200/70',
              )}
            >
              <label className={cn('flex flex-1 items-center gap-3 text-sm font-medium', disabled ? 'cursor-not-allowed opacity-60' : 'cursor-pointer')}>
                <input type="checkbox" checked={on} disabled={disabled} onChange={() => toggle(k)} className="size-5 shrink-0 accent-leaf-600" />
                <Icon className={cn('size-5', on ? 'text-leaf-700' : 'text-ink-500')} aria-hidden />
                <span className={on ? 'font-semibold text-leaf-700' : 'text-ink-700'}>{name}</span>
              </label>
              {on && (
                <span className="flex gap-1">
                  <IconButton label={t('nav.quickBar.up', { name })} className="size-10 rounded-full aria-disabled:cursor-not-allowed aria-disabled:opacity-40" aria-disabled={i === 0} onClick={() => move(i, -1)}>
                    <ChevronUp className="size-5" />
                  </IconButton>
                  <IconButton label={t('nav.quickBar.down', { name })} className="size-10 rounded-full aria-disabled:cursor-not-allowed aria-disabled:opacity-40" aria-disabled={i === chosen.length - 1} onClick={() => move(i, 1)}>
                    <ChevronDown className="size-5" />
                  </IconButton>
                </span>
              )}
            </li>
          )
        })}
      </ul>
      <div className="mt-3">
        <Button onClick={() => setQuickBar(null)}>
          <RotateCcw className="size-4" /> {t('nav.quickBar.reset')}
        </Button>
      </div>
    </Card>
  )
}
