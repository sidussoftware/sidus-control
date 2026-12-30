/** The 6 digits of a one-time code, which some apps copy as "123 456"; undefined if they are not 6. */
export function readCode(text: string) {
  const code = text.replace(/\s/g, '')
  return /^\d{6}$/.test(code) ? code : undefined
}
