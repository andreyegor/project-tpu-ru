import { describe, expect, it } from 'vitest'
import { resolveExternalLinkLabel } from './resolveExternalLinkLabel'

describe('resolveExternalLinkLabel', () => {
  it('keeps declared platform name when hostname matches', () => {
    expect(resolveExternalLinkLabel('https://gitlab.com/org/repo', 'GitLab')).toBe('GitLab')
    expect(resolveExternalLinkLabel('https://www.figma.com/file/123', 'Figma')).toBe('Figma')
    expect(resolveExternalLinkLabel('https://company.atlassian.net/browse/PRJ-1', 'Jira')).toBe('Jira')
    expect(resolveExternalLinkLabel('https://t.me/my_channel', 'Telegram')).toBe('Telegram')
  })

  it('returns actual hostname when declared name does not match URL domain', () => {
    expect(resolveExternalLinkLabel('https://app.cyberpolygon.com/', 'GitLab')).toBe('app.cyberpolygon.com')
    expect(resolveExternalLinkLabel('https://app.cyberpolygon.com/', 'Jira')).toBe('app.cyberpolygon.com')
    expect(resolveExternalLinkLabel('https://app.cyberpolygon.com/', 'Figma')).toBe('app.cyberpolygon.com')
  })

  it('falls back to hostname or default label when name is missing or URL is invalid', () => {
    expect(resolveExternalLinkLabel('https://example.org/docs', '')).toBe('example.org')
    expect(resolveExternalLinkLabel('https://example.org/docs', 'Unknown')).toBe('example.org')
    expect(resolveExternalLinkLabel('not-a-valid-url', 'GitLab')).toBe('GitLab')
    expect(resolveExternalLinkLabel('not-a-valid-url')).toBe('Платформа')
  })
})
