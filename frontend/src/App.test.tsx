import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { axe } from 'vitest-axe'
import App from './App'

afterEach(cleanup)

it('shows the product name as the main heading', () => {
  render(<App />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Sidus Control')
})

it('has no accessibility violations', async () => {
  const { container } = render(<App />)

  // jsdom cannot compute colours, so contrast is not checkable here.
  const results = await axe(container, { rules: { 'color-contrast': { enabled: false } } })

  expect(results.violations).toEqual([])
})
