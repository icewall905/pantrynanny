import { useEffect, useRef, useState, type ChangeEvent, type InputHTMLAttributes, type KeyboardEvent } from 'react'
import { useDebounced } from '../hooks/useDebounced'
import { Input } from './ui'

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'defaultValue'> & {
  /** the search in use (URL param, filter state) */
  value: string
  /** called once typing pauses, or at once on Enter */
  onSearch: (v: string) => void
  delay?: number
  /** a bare <input> styled by className instead of the shared Input look */
  plain?: boolean
}

/**
 * Search box that keeps what is typed to itself and reports it after a short pause, so fast
 * typing never waits on (or is overwritten by) a URL update, a fetch or a re-render of the list.
 */
export function SearchField({ value, onSearch, delay = 300, plain, onKeyDown, ...rest }: Props) {
  const [text, setText] = useState(value)
  const sent = useRef(value)
  const cb = useRef(onSearch)
  useEffect(() => {
    cb.current = onSearch
  })
  // changed from outside (cleared, back button): show it
  useEffect(() => {
    if (value !== sent.current) {
      sent.current = value
      setText(value)
    }
  }, [value])
  const settled = useDebounced(text, delay)
  useEffect(() => {
    if (settled !== sent.current) {
      sent.current = settled
      cb.current(settled)
    }
  }, [settled])
  const props = {
    type: 'search',
    ...rest,
    value: text,
    onChange: (e: ChangeEvent<HTMLInputElement>) => setText(e.target.value),
    onKeyDown: (e: KeyboardEvent<HTMLInputElement>) => {
      if (e.key === 'Enter' && text !== sent.current) {
        sent.current = text
        cb.current(text)
      }
      onKeyDown?.(e)
    },
  }
  return plain ? <input {...props} /> : <Input {...props} />
}
