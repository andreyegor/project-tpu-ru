import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { partnerQueryKeys } from '@/entities/partner'
import { CustomerPicker } from './CustomerPicker'

function renderPicker(value: string, name: string) {
  const client = new QueryClient()
  client.setQueryData(partnerQueryKeys.search(''), {
    pages: [{ partners: [{ id: '12345678', name: 'ТПУ' }], nextOffset: 1 }],
    pageParams: [0],
  })
  return renderToStaticMarkup(
    <QueryClientProvider client={client}>
      <CustomerPicker value={value} name={name} onChange={vi.fn()} isBlink={false} />
    </QueryClientProvider>
  )
}

describe('customer picker', () => {
  it('restores a user with the same numeric ID as an organization without searching for them again', () => {
    const markup = renderPicker('user:12345678', 'Иван Петров')
    expect(markup).toContain('Иван Петров · №12345678')
    expect(markup).toContain('Поиск по имени, фамилии или ID')
    expect(markup).not.toContain('ТПУ · №12345678')
    expect(markup).not.toContain('Показать ещё')
  })

  it('keeps an organization outside the first page visible while more choices are available', () => {
    const markup = renderPicker('partner2', 'Другая организация')
    expect(markup).toContain('Другая организация · №partner2')
    expect(markup).toContain('Поиск по названию организации')
    expect(markup).toContain('Показать ещё')
  })
})
