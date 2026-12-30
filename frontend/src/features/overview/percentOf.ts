/** From 0 to 100, or null for a server that says it has no memory or disk at all. */
export const percentOf = (used: number, total: number) => (total > 0 ? (100 * used) / total : null)
