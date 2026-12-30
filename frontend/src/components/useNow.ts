import { useEffect, useState } from 'react'

/** The current time, so that "12 minutes ago" goes on also when the data stays the same. */
export function useNow() {
  const [now, setNow] = useState(() => new Date())
  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), 15_000)
    return () => clearInterval(timer)
  }, [])
  return now
}
