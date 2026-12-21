interface PopupSize {
  width: number
  height: number
}

export function getAnchoredPopupPosition(
  anchor: Pick<DOMRect, 'left' | 'top' | 'bottom'>,
  popup: PopupSize,
  viewport: PopupSize,
  gap: number,
  padding: number,
) {
  const maxLeft = Math.max(padding, viewport.width - padding - popup.width)
  const left = Math.min(Math.max(padding, anchor.left), maxLeft)
  const below = anchor.bottom + gap
  const above = anchor.top - gap - popup.height
  const maxTop = viewport.height - padding - popup.height

  if (below <= maxTop) return { top: below, left }
  if (above >= padding) return { top: above, left }
  return { top: Math.max(padding, maxTop), left }
}
