// В черновиках сохраняем прежние ID организаций. Двоеточие не входит в алфавит NanoID.
export function customerKey(partner: { id: string; userPartnerId?: number }): string {
  return partner.userPartnerId == null ? partner.id : `user:${partner.userPartnerId}`
}

export function customerIds(key: string) {
  return key.startsWith('user:')
    ? { userPartnerId: Number(key.slice(5)) }
    : { partnerId: key }
}
