import { expect, it } from 'vitest'
import { getAnchoredPopupPosition } from './getAnchoredPopupPosition'

const viewport = { width: 500, height: 600 }
const popup = { width: 200, height: 100 }

it('positions the popup below the anchor when there is space', () => {
  expect(getAnchoredPopupPosition({ left: 100, top: 50, bottom: 80 }, popup, viewport, 8, 16))
    .toEqual({ top: 88, left: 100 })
})

it('opens upward near the bottom and clamps the horizontal position', () => {
  expect(getAnchoredPopupPosition({ left: 420, top: 520, bottom: 560 }, popup, viewport, 8, 16))
    .toEqual({ top: 412, left: 284 })
})

it('preserves viewport padding when the popup is larger than the viewport', () => {
  expect(getAnchoredPopupPosition(
    { left: 50, top: 250, bottom: 280 },
    { width: 550, height: 650 },
    viewport,
    8,
    16,
  )).toEqual({ top: 16, left: 16 })
})
