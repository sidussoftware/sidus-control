import { render } from '@testing-library/react'
import { expect, it } from 'vitest'
import { expectAccessible } from '../testing'
import { StatusLabel } from './StatusLabel'

it('says the state with a text and a different icon for each tone', async () => {
  const { container } = render(
    <>
      <StatusLabel tone="ok">Reachable</StatusLabel>
      <StatusLabel tone="problem">Not answering</StatusLabel>
      <StatusLabel tone="warning">Old</StatusLabel>
      <StatusLabel tone="neutral">Unknown</StatusLabel>
    </>,
  )

  expect(container.textContent).toBe('ReachableNot answeringOldUnknown')
  const shapes = [...container.querySelectorAll('svg')].map((svg) => svg.innerHTML)
  expect(new Set(shapes).size).toBe(4)
  await expectAccessible(container)
})
