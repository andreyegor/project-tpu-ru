// В черновиках сохраняем прежние ID организаций. Двоеточие не входит в алфавит NanoID.
export function customerKey(partner: { id: string; userPartnerId?: number }): string {
  return partner.userPartnerId == null ? partner.id : `user:${partner.userPartnerId}`
}

// Данные восстановленного черновика не типизированы. Принимаем только NanoId[8]
// организации или точную десятичную запись UserId (Int) из ответа сервера.
export function customerIds(key: unknown) {
  if (typeof key !== 'string') return undefined
  if (/^[A-Za-z0-9_-]{8}$/.test(key)) return { partnerId: key }
  if (!key.startsWith('user:')) return undefined
  const rawId = key.slice(5)
  const id = Number(rawId)
  if (!Number.isInteger(id) || id < -2147483648 || id > 2147483647 || String(id) !== rawId) return undefined
  return { userPartnerId: id }
}
