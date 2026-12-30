import type { ComponentProps } from 'react'

export function Button({ primary, ...props }: ComponentProps<'button'> & { primary?: boolean }) {
  return (
    <button type="button" className={primary ? 'button button-primary' : 'button'} {...props} />
  )
}
