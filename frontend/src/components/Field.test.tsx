import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it } from 'vitest'
import i18n from '../i18n'
import { expectAccessible } from '../testing'
import { Field } from './Field'

beforeEach(() => i18n.changeLanguage('en'))

it('ties hint and error to the input', async () => {
  const { container, rerender } = render(<Field label="Name" hint="Any name" />)
  const input = screen.getByLabelText('Name')
  expect(input.getAttribute('aria-invalid')).toBeNull()

  rerender(<Field label="Name" hint="Any name" error="errors.NAME_TAKEN" />)

  expect(input.getAttribute('aria-invalid')).toBe('true')
  const described = input.getAttribute('aria-describedby')!.split(' ')
  expect(described.map((id) => document.getElementById(id)!.textContent)).toEqual([
    'Another server already has this name.',
    'Any name',
  ])
  await expectAccessible(container)
})

it('shows and hides a password', async () => {
  render(<Field label="Password" type="password" />)
  const input = screen.getByLabelText('Password') as HTMLInputElement
  expect(input.type).toBe('password')

  await userEvent.click(screen.getByRole('button', { name: 'Show password' }))
  expect(input.type).toBe('text')

  await userEvent.click(screen.getByRole('button', { name: 'Hide password' }))
  expect(input.type).toBe('password')
})

it('leaves what is typed as it is, and hides the password again on submit', async () => {
  render(
    <form onSubmit={(event) => event.preventDefault()}>
      <Field label="Password" type="password" />
    </form>,
  )
  const input = screen.getByLabelText('Password') as HTMLInputElement
  expect(input.getAttribute('spellcheck')).toBe('false')
  expect(input.getAttribute('autocapitalize')).toBe('none')
  expect(input.getAttribute('autocorrect')).toBe('off')

  await userEvent.click(screen.getByRole('button', { name: 'Show password' }))
  await userEvent.type(input, 'secret{Enter}')

  expect(input.type).toBe('password')
  expect(input.value).toBe('secret')
})
