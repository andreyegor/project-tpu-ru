import { renderToStaticMarkup } from 'react-dom/server'
import { expect, it } from 'vitest'
import styles from '../Skeleton.module.css'
import { TextSkeleton } from './TextSkeleton'

it('keeps the showcase theme and sizing on each shared skeleton row', () => {
  const html = renderToStaticMarkup(
    <TextSkeleton
      rows={2}
      filled
      className="placeholder"
      style={{ width: 10 }}
      width={120}
      height="1em"
    />
  )

  expect(html.match(/aria-hidden="true"/g)).toHaveLength(2)
  expect(html.match(/placeholder/g)).toHaveLength(2)
  expect(html).toContain(styles.filled)
  expect(html).toContain('width:120px')
  expect(html).toContain('height:1em')
})
