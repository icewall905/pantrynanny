import i18n from 'i18next'
import { initReactI18next } from 'react-i18next'
import da from './da.json'
import en from './en.json'

const stored = (() => {
  try {
    return localStorage.getItem('pn.locale')
  } catch {
    return null
  }
})()

type Dict = Record<string, unknown>

// Scanner/offline ticket ships its own strings as scan.<lng>.json; merge them under "scan"
// (unless the file already has a top-level "scan" key).
const scanFiles = import.meta.glob<Dict>('./scan.*.json', { eager: true, import: 'default' })
function scanFor(lng: 'da' | 'en'): Dict {
  const d = scanFiles[`./scan.${lng}.json`]
  if (!d) return {}
  return 'scan' in d ? d : { scan: d }
}

// Feature strings live in features/<name>.<lng>.json and are merged under the key <name>
// (offers.da.json -> t('offers.…')), so features can be added without touching da.json/en.json.
const featureFiles = import.meta.glob<Dict>('./features/*.json', { eager: true, import: 'default' })
function featuresFor(lng: 'da' | 'en'): Dict {
  const out: Dict = {}
  for (const [path, d] of Object.entries(featureFiles)) {
    const m = /\/features\/([\w-]+)\.(da|en)\.json$/.exec(path)
    if (m && m[2] === lng) out[m[1]] = d
  }
  return out
}

// One level deep: a feature file named like an existing section (nav) adds keys to it.
function merge(...parts: Dict[]): Dict {
  const out: Dict = {}
  for (const part of parts)
    for (const [k, v] of Object.entries(part)) {
      const prev = out[k]
      const both = prev && v && typeof prev === 'object' && typeof v === 'object'
      out[k] = both ? { ...(prev as Dict), ...(v as Dict) } : v
    }
  return out
}

void i18n.use(initReactI18next).init({
  resources: {
    da: { translation: merge(da, scanFor('da'), featuresFor('da')) },
    en: { translation: merge(en, scanFor('en'), featuresFor('en')) },
  },
  lng: stored ?? 'da',
  fallbackLng: 'da',
  interpolation: { escapeValue: false },
})

export function setLocale(lng: 'da' | 'en') {
  void i18n.changeLanguage(lng)
  document.documentElement.lang = lng
  try {
    localStorage.setItem('pn.locale', lng)
  } catch {
    /* ignore */
  }
}

export default i18n
