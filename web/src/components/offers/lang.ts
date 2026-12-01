import { useTranslation } from 'react-i18next'
import { langOf } from '../../lib/offers'

/** Danish unless the app runs in English (offer helpers take 'da' | 'en'). */
export function useOfferLang() {
  const { i18n } = useTranslation()
  return langOf(i18n.language)
}
