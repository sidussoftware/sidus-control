import i18n from 'i18next'
import { initReactI18next } from 'react-i18next'
import en from './en.json'
import it from './it.json'

export type Language = 'en' | 'it'

i18n.on('languageChanged', (language) => {
  document.documentElement.lang = language
})

void i18n.use(initReactI18next).init({
  resources: { en: { translation: en }, it: { translation: it } },
  lng: /^it\b/i.test(navigator.language) ? 'it' : 'en',
  fallbackLng: 'en',
  initAsync: false,
  interpolation: { escapeValue: false }, // React does it
})

export default i18n

function format(value: number, options: Intl.NumberFormatOptions) {
  return new Intl.NumberFormat(i18n.language, options).format(value)
}

const BYTE_UNITS = ['byte', 'kilobyte', 'megabyte', 'gigabyte', 'terabyte']

/** "3.8 GB". 1 GB is 1024³ bytes, as in `free -h` and `df -h`. */
export function formatBytes(bytes: number) {
  let value = bytes
  let unit = 0
  while (Math.round(value) >= 1024 && unit < BYTE_UNITS.length - 1) {
    value /= 1024
    unit++
  }
  return format(value, {
    style: 'unit',
    unit: BYTE_UNITS[unit],
    maximumFractionDigits: value < 10 ? 1 : 0,
  })
}

/** "1.8 Mbit/s", from bytes per second. */
export function formatRate(bytesPerSecond: number) {
  const megabits = (bytesPerSecond * 8) / 1_000_000
  const digits = megabits < 1 ? 2 : megabits < 10 ? 1 : 0
  return `${format(megabits, { maximumFractionDigits: digits })}\u00a0Mbit/s`
}

/** How long it is from `date` to `now`: "12 min", "3 hours", "21 days". Never less than a minute. */
export function formatSince(date: Date | string, now: Date) {
  const minutes = Math.max(1, Math.floor((now.getTime() - new Date(date).getTime()) / 60_000))
  if (minutes < 60) return format(minutes, { style: 'unit', unit: 'minute' })
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return format(hours, { style: 'unit', unit: 'hour', unitDisplay: 'long' })
  return format(Math.floor(hours / 24), { style: 'unit', unit: 'day', unitDisplay: 'long' })
}
