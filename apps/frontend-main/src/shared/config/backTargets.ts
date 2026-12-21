import { ROUTES } from './routes'

/**
 * Названия страниц для кнопки «назад». Единственное место, где живут эти
 * формулировки: рядом со стрелкой выводится только само название.
 *
 * Название пишется в именительном падеже и ровно так, как страница называется
 * в интерфейсе. Отсюда главное свойство словаря: чтобы добавить страницу,
 * не нужно решать ни падеж, ни предлог — достаточно скопировать заголовок.
 */
const TARGETS: Array<[path: string, label: string]> = [
  // Порядок важен: выигрывает первое совпадение, поэтому вложенные пути
  // идут раньше своих разделов.
  [ROUTES.ACTIVITY.MY_PROJECTS, 'Мои проекты'],
  [ROUTES.ACTIVITY.MY_APPLICATIONS, 'Мои отклики'],
  [ROUTES.ACTIVITY.FAVORITES, 'Понравившиеся'],

  // От лэндинга отличается отсутствием уточнения «платформы» — таб называется
  // ровно так, как написано на нём самом.
  [ROUTES.MANAGE.PROJECTS, 'Все проекты'],
  [ROUTES.MANAGE.TEAMS, 'Отклики и команда'],
  [ROUTES.MANAGE.GRADES, 'Оценка участников'],

  [ROUTES.MODERATION.PROJECTS, 'Модерация проектов'],
  [ROUTES.MODERATION.COMPLAINTS, 'Входящие жалобы'],

  [ROUTES.PROJECTS.CREATE, 'Создание проекта'],
  [ROUTES.PROJECTS.RECRUITMENT, 'Проекты в наборе'],
  [ROUTES.PROJECTS.IN_PROGRESS, 'Проекты в работе'],
  // TODO: подставлять название самого проекта — «Проект» в одиночку пустовато.
  // Данные лежат в кеше запросов, но подстановку придётся вынести слоем выше:
  // shared не имеет права ходить в entities.
  [ROUTES.PROJECTS.PROJECT, 'Проект'],
  // Страницы ещё нет — /projects редиректит на набор, поэтому подпись спит.
  // TODO: название временное, дизайнер вернётся с финальным.
  [ROUTES.PROJECTS.BASE, 'Все проекты платформы'],

  // TODO: сюда же просится имя пользователя вместо описания типа страницы.
  [ROUTES.PROFILE.BY_ID, 'Профиль'],
  [ROUTES.PROFILE.BASE, 'Мой профиль'],

  [ROUTES.NOTIFICATION.BASE, 'Уведомления'],

  [ROUTES.MAIN, 'Моя платформа']
]

/*
 * Сюда намеренно не попали /activity, /manage и /moderation: они редиректят
 * на первый таб через replace, то есть даже не занимают запись в истории
 * и целью возврата стать не могут.
 *
 * Не попал и /login: возвращать на экран входа нельзя, такая запись уводит
 * пользователя из приложения. Для неё сработает фолбэк страницы.
 */

/** Совпадает ли адрес с шаблоном маршрута: сравниваем посегментно, `:id` — джокер. */
const matches = (pattern: string, path: string) => {
  const p = pattern.split('/')
  const a = path.split('/')
  return p.length === a.length && p.every((seg, i) => seg.startsWith(':') || seg === a[i])
}

const splitRoute = (url: string): [path: string, hash: string] => {
  const hashStart = url.indexOf('#')
  return hashStart === -1 ? [url, ''] : [url.slice(0, hashStart), url.slice(hashStart)]
}

/**
 * Название страницы по её адресу. `url` — путь вместе с хэшем, потому что
 * разделы «Моей платформы» различаются только хэшем.
 *
 * Вернёт null, если страницу возвращать некуда (вход, 404, редирект-раздел) —
 * вызывающий код в этом случае уходит на фолбэк.
 */
export const backLabel = (url: string): string | null => {
  const [path, hash] = splitRoute(url)
  const found = TARGETS.find(([pattern]) => {
    const [patternPath, patternHash] = splitRoute(pattern)
    return patternHash === hash && matches(patternPath, path)
  })
  return found ? found[1] : null
}
