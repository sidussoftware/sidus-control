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

/** What is not known is a dash, never a zero. */
function format(value: number | null, options: Intl.NumberFormatOptions) {
  if (value === null) return '–'
  return new Intl.NumberFormat(i18n.language, options).format(value)
}

const BYTE_UNITS = ['byte', 'kilobyte', 'megabyte', 'gigabyte', 'terabyte']

/** The unit to write a size in, as an exponent of 1024. */
function unitOf(bytes: number) {
  let unit = 0
  while (Math.round(bytes / 1024 ** unit) >= 1024 && unit < BYTE_UNITS.length - 1) unit++
  return unit
}

/** "3.8 GB". 1 GB is 1024³ bytes, as in `free -h` and `df -h`. */
export function formatBytes(bytes: number | null) {
  if (bytes === null) return format(null, {})
  const unit = unitOf(bytes)
  const value = bytes / 1024 ** unit
  return format(value, {
    style: 'unit',
    unit: BYTE_UNITS[unit],
    maximumFractionDigits: value < 10 ? 1 : 0,
  })
}

/** "2.2" and "3.8 GB": both in the unit of the total, and with as many decimals. */
export function formatUsage(used: number, total: number) {
  const scale = 1024 ** unitOf(total)
  const digits = total / scale < 10 ? 1 : 0
  return {
    used: format(used / scale, { minimumFractionDigits: digits, maximumFractionDigits: digits }),
    total: formatBytes(total),
  }
}

/** "9%", from 0 to 100. */
export function formatPercent(value: number | null) {
  return format(value, { style: 'unit', unit: 'percent', maximumFractionDigits: 0 })
}

/** "1.8", from bytes per second. */
export function formatMegabits(bytesPerSecond: number | null) {
  if (bytesPerSecond === null) return format(null, {})
  const megabits = (bytesPerSecond * 8) / 1_000_000
  const digits = megabits < 1 ? 2 : megabits < 10 ? 1 : 0
  return format(megabits, {
    maximumFractionDigits: digits,
    notation: megabits < 10_000 ? 'standard' : 'compact',
  })
}

/** "1.8 Mbit/s", from bytes per second. */
export function formatRate(bytesPerSecond: number | null) {
  if (bytesPerSecond === null) return format(null, {})
  return `${formatMegabits(bytesPerSecond)}\u00a0Mbit/s`
}

/** How long it is from `date` to `now`: "12 min", "3 hours", "21 days". Never less than a minute. */
export function formatSince(date: Date | string, now: Date) {
  const minutes = Math.max(1, Math.floor((now.getTime() - new Date(date).getTime()) / 60_000))
  if (minutes < 60) return format(minutes, { style: 'unit', unit: 'minute' })
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return format(hours, { style: 'unit', unit: 'hour', unitDisplay: 'long' })
  return format(Math.floor(hours / 24), { style: 'unit', unit: 'day', unitDisplay: 'long' })
}

const TIME = { hour: '2-digit', minute: '2-digit' } as const
const DAY = { day: 'numeric', month: 'short' } as const
const DATE_PARTS = { time: TIME, day: DAY, both: { ...DAY, ...TIME } }

/** "14:32", "28 Dec" or both, in the browser's time zone. */
export function formatDate(date: Date | string, parts: keyof typeof DATE_PARTS) {
  return new Intl.DateTimeFormat(i18n.language, DATE_PARTS[parts]).format(new Date(date))
}

/** The values for a text with a moment in it: only the time, or the text `…_date` if not today. */
export function formatMoment(date: Date | string, now: Date) {
  return new Date(date).toDateString() === now.toDateString()
    ? { time: formatDate(date, 'time') }
    : { context: 'date', time: formatDate(date, 'both') }
}
