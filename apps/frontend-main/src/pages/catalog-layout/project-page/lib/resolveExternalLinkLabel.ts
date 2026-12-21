const PLATFORM_HOST_ALIASES: Record<string, string[]> = {
  telegram: ['t.me', 'telegram'],
  yandex: ['yandex', 'ya.ru'],
  google: ['google', 'docs.google', 'drive.google'],
  vk: ['vk.com', 'vk.ru'],
  github: ['github'],
  gitlab: ['gitlab'],
  jira: ['atlassian', 'jira'],
  figma: ['figma'],
  miro: ['miro'],
  notion: ['notion'],
  trello: ['trello'],
  bitbucket: ['bitbucket'],
  confluence: ['atlassian', 'confluence'],
  youtrack: ['youtrack', 'jetbrains'],
}

/**
 * Проверяет, соответствует ли заявленное название платформы фактическому домену ссылки.
 * Если ссылка ведёт на другой домен (например, GitLab -> app.cyberpolygon.com), возвращает домен,
 * чтобы пользователь не был введён в заблуждение подписью.
 */
export const resolveExternalLinkLabel = (url: string, declaredName?: string): string => {
  const trimmedName = declaredName?.trim()
  const hasValidName = Boolean(trimmedName && trimmedName !== 'Unknown')

  let hostname = ''
  try {
    hostname = new URL(url).hostname.replace(/^www\./i, '')
  } catch {
    return hasValidName ? trimmedName! : 'Платформа'
  }

  if (!hostname) {
    return hasValidName ? trimmedName! : 'Платформа'
  }

  if (!hasValidName) {
    return hostname
  }

  const normalizedName = trimmedName!.toLowerCase().replace(/[^a-z0-9а-яё]/gi, '')
  const lowerHost = hostname.toLowerCase()

  if (normalizedName && lowerHost.includes(normalizedName)) {
    return trimmedName!
  }

  const aliasKeywords = PLATFORM_HOST_ALIASES[normalizedName]
  if (aliasKeywords?.some((kw) => lowerHost.includes(kw))) {
    return trimmedName!
  }

  return hostname
}
