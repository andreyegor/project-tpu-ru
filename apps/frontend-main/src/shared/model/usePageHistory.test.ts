import { beforeEach, describe, expect, it } from 'vitest'
import { usePageHistoryStore } from './usePageHistory'

describe('page history store', () => {
  beforeEach(() => usePageHistoryStore.setState(usePageHistoryStore.getInitialState()))

  it('pushes new URLs, omits consecutive duplicates and preserves fragments', () => {
    const { pushPath } = usePageHistoryStore.getState()
    pushPath('/activity#my-projects')
    pushPath('/activity#my-projects')
    pushPath('/activity#my-applications')
    expect(usePageHistoryStore.getState().historyStack).toEqual([
      '/activity#my-projects', '/activity#my-applications'
    ])
  })

  it('replaces the latest entry, including on an empty stack', () => {
    const { replacePath, pushPath } = usePageHistoryStore.getState()
    replacePath('/')
    pushPath('/projects')
    replacePath('/projects/recruitment')
    expect(usePageHistoryStore.getState().historyStack).toEqual(['/', '/projects/recruitment'])
  })

  it('handles a backward navigation and a later forward navigation', () => {
    const { pushPath, popPath } = usePageHistoryStore.getState()
    pushPath('/')
    pushPath('/projects/recruitment')
    pushPath('/projects/42')
    popPath('/projects/recruitment')
    expect(usePageHistoryStore.getState().historyStack).toEqual(['/', '/projects/recruitment'])
    popPath('/projects/42')
    expect(usePageHistoryStore.getState().historyStack).toEqual(['/', '/projects/recruitment', '/projects/42'])
  })

  it('keeps the most recent matching entry after a multi-step backward navigation', () => {
    const { pushPath, popPath } = usePageHistoryStore.getState()
    pushPath('/')
    pushPath('/profile')
    pushPath('/')
    pushPath('/projects/recruitment')
    pushPath('/projects/42')
    popPath('/')
    expect(usePageHistoryStore.getState().historyStack).toEqual(['/', '/profile', '/'])
  })

  it('records the starting URL when loaded directly', () => {
    usePageHistoryStore.getState().popPath('/projects/42')
    expect(usePageHistoryStore.getState().historyStack).toEqual(['/projects/42'])
  })
})
