import { render, screen } from '@testing-library/react'
import { beforeEach, expect, it } from 'vitest'
import { ApiError } from '../api/client'
import i18n from '../i18n'
import '../testing'
import { ErrorMessage } from './ErrorMessage'

beforeEach(() => i18n.changeLanguage('it'))

it.each([
  [540, 'Troppi tentativi sbagliati. Riprova tra 9 minuti.'],
  [481, 'Troppi tentativi sbagliati. Riprova tra 9 minuti.'],
  [60, 'Troppi tentativi sbagliati. Riprova tra un minuto.'],
])('shows how long to wait on 429 (%i seconds)', (retryAfter, text) => {
  render(<ErrorMessage error={new ApiError(429, 'TOO_MANY_ATTEMPTS', {}, retryAfter)} />)

  expect(screen.getByRole('alert').textContent).toBe(text)
})

it.each([new ApiError(502, 'SOMETHING_NEW'), new Error('Internal detail')])(
  'shows a generic text for what it does not know',
  (error) => {
    render(<ErrorMessage error={error} />)

    expect(screen.getByRole('alert').textContent).toBe(
      'Qualcosa è andato storto. Riprova tra poco.',
    )
  },
)
