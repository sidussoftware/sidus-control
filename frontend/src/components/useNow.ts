import { useEffect, useState } from 'react'
import { serverNow } from '../api/clock'

/** The current time, so that "12 minutes ago" goes on also when the data stays the same. */
export function useNow() {
  const [now, setNow] = useState(serverNow)
  useEffect(() => {
    const timer = setInterval(() => setNow(serverNow()), 15_000)
    return () => clearInterval(timer)
  }, [])
  return now
}
