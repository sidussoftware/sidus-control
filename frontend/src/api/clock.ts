let offset = 0

/** Takes the time from the `Date` header of an answer: the clock of the browser may be wrong. */
export function setClock(date: string | null) {
  const time = Date.parse(date ?? '')
  if (!Number.isNaN(time)) offset = time - Date.now()
}

/** What time it is for the server, whose times the pages show. */
export const serverNow = () => new Date(Date.now() + offset)
