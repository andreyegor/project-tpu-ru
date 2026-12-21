// @vitest-environment jsdom
import { act, fireEvent, render, renderHook, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it, vi } from 'vitest'
import { browser } from './app'
import { copyToClipboard, useMobileChrome } from '@/shared/lib'
import { AnchoredPopup } from '@/shared/ui/anchored-popup'
import { InfoTooltip } from '@/shared/ui/info-tooltip'
import { Modal } from '@/shared/ui/modals/modal'
import { calculateProgress } from '@/shared/utils/progress/calculateProgress'

it.each([
  { values: [], percent: 0 },
  { values: [undefined, null, '', '   ', 0, false, {}, [], [{ name: ' ' }]], percent: 0 },
  { values: ['проект', 1, { name: 'Роль' }, { selected: true }, [0, true], [{ name: 'ПК' }], ['x']], percent: 100 },
  { values: [[{ enabled: false }], [''], { count: 1 }], percent: 33 }
])('оценивает заполненность разнородных полей на $percent%', ({ values, percent }) => {
  expect(calculateProgress(values)).toBe(percent)
})

it('скрывает мобильную шапку при прокрутке, игнорирует попап и показывает панель у конца страницы', () => {
  browser(390)
  const { result, rerender } = renderHook(
    ({ path, enabled }) => useMobileChrome(enabled, path),
    { initialProps: { path: '/projects', enabled: true } }
  )
  const { container } = render(<section><div data-chrome-ignore /></section>)
  const scroller = container.firstElementChild!
  const popup = scroller.firstElementChild!
  for (const element of [scroller, popup]) {
    Object.defineProperties(element, { clientHeight: { value: 500 }, scrollHeight: { value: 1500 } })
  }
  const scroll = (y: number) => fireEvent.scroll(scroller, { target: { scrollTop: y } })
  scroll(0)
  scroll(24)
  expect(result.current).toMatchObject({ headerTransform: 'translateY(-24px)', headerAnimate: false })
  scroll(180)
  expect(result.current).toMatchObject({ panelHidden: true, searchState: 'top', searchTop: 0 })
  fireEvent.scroll(popup, { target: { scrollTop: 10 } })
  scroll(176)
  expect(result.current.panelHidden).toBe(true)
  scroll(171)
  expect(result.current).toMatchObject({ panelHidden: false, searchState: 'header' })
  scroll(800)
  expect(result.current.panelHidden).toBe(true)
  scroll(1000)
  expect(result.current.panelHidden).toBe(false)
  rerender({ path: '/activity', enabled: false })
  scroll(120)
  expect(result.current.searchState).toBe('static')
})

it('возвращает поиск после сокращения списка даже без нового события прокрутки', async () => {
  browser(390)
  const { result } = renderHook(() => useMobileChrome())
  const { container } = render(<section>Проекты</section>)
  Object.defineProperties(container, { clientHeight: { value: 200 }, scrollHeight: { value: 1000 } })
  fireEvent.scroll(container)
  fireEvent.scroll(container, { target: { scrollTop: 300 } })
  expect(result.current.panelHidden).toBe(true)
  container.scrollTop = 0
  container.append(document.createTextNode('Нет результатов'))
  await waitFor(() => expect(result.current.searchState).toBe('static'))
  expect(result.current.panelHidden).toBe(false)
})

it('копирует ссылку через Clipboard API без создания поля', async () => {
  userEvent.setup()
  const url = 'https://example.org/projects/1'
  expect(await copyToClipboard(url)).toBe(true)
  expect(await navigator.clipboard.readText()).toBe(url)
  expect(screen.queryByRole('textbox')).toBeNull()
})

it.each([true, false])('после запрета Clipboard API удаляет временное поле, результат копирования %s', async ok => {
  userEvent.setup()
  vi.spyOn(navigator.clipboard, 'writeText').mockRejectedValue(new Error('denied'))
  const copy = vi.fn(() => {
    const field = document.activeElement as HTMLTextAreaElement
    expect(field).toHaveValue('ТПУ')
    expect(field.selectionEnd).toBe(3)
    return ok
  })
  const original = Object.getOwnPropertyDescriptor(document, 'execCommand')
  Object.defineProperty(document, 'execCommand', { configurable: true, value: copy })
  try {
    expect(await copyToClipboard('ТПУ')).toBe(ok)
    expect(copy).toHaveBeenCalledWith('copy')
    expect(screen.queryByRole('textbox')).toBeNull()
  } finally {
    if (original) Object.defineProperty(document, 'execCommand', original)
    else Reflect.deleteProperty(document, 'execCommand')
  }
})

it('удерживает фокус в диалоге и возвращает его после закрытия', async () => {
  const close = vi.fn()
  const user = userEvent.setup({ delay: null })
  const dialog = (open: boolean, onClose = close) => <>
    <button>Открыть</button>
    <Modal isOpen={open} onClose={onClose}>
      <input aria-label="Имя" />
      <button>Сохранить</button>
    </Modal>
  </>
  const { rerender } = render(dialog(false))
  const trigger = screen.getByText('Открыть')
  trigger.focus()
  rerender(dialog(true))
  const first = screen.getByLabelText('Имя')
  const last = screen.getByText('Сохранить')
  for (const field of [first, last]) Object.defineProperty(field, 'offsetParent', { value: document.body })
  await waitFor(() => expect(first).toHaveFocus())
  await user.tab({ shift: true })
  expect(last).toHaveFocus()
  const latest = vi.fn()
  rerender(dialog(true, latest))
  expect(last).toHaveFocus()
  await user.keyboard('{Escape}')
  expect(latest).toHaveBeenCalledOnce()
  expect(close).not.toHaveBeenCalled()
  rerender(dialog(true))
  await user.tab()
  expect(first).toHaveFocus()
  const overlay = screen.getByRole('dialog').parentElement!
  fireEvent.mouseDown(first)
  fireEvent.mouseUp(overlay)
  expect(close).not.toHaveBeenCalled()
  await user.click(overlay)
  expect(close).toHaveBeenCalledOnce()
  rerender(dialog(false))
  expect(trigger).toHaveFocus()
})

it('не закрывает подсказку при переводе мыши с кнопки на содержимое', () => {
  vi.useFakeTimers()
  const close = vi.fn()
  render(<AnchoredPopup trigger={<button>Команда</button>} onClose={close} closeDelayMs={120}>
    <p>Участники</p>
  </AnchoredPopup>)
  const trigger = screen.getByText('Команда')
  fireEvent.mouseEnter(trigger)
  const content = screen.getByText('Участники')
  fireEvent.mouseLeave(trigger)
  fireEvent.mouseEnter(content)
  act(() => vi.advanceTimersByTime(150))
  fireEvent.scroll(content)
  fireEvent.resize(window)
  expect(close).not.toHaveBeenCalled()
  fireEvent.mouseLeave(content)
  act(() => vi.advanceTimersByTime(120))
  expect(close).toHaveBeenCalledOnce()
  expect(screen.queryByText('Участники')).toBeNull()
})

it('при нажатии внутри попапа не переходит по карточке и закрывается по нажатию снаружи', async () => {
  const user = userEvent.setup({ delay: null })
  const follow = vi.fn()
  render(<article onClick={follow}>
    <AnchoredPopup trigger={<button>Навыки</button>} triggerOn="click" title="Компетенция">
      <button>TypeScript</button>
    </AnchoredPopup>
  </article>)
  const trigger = screen.getByText('Навыки')
  await user.hover(trigger)
  expect(screen.queryByText('Компетенция')).toBeNull()
  await user.click(trigger)
  await user.click(screen.getByText('TypeScript'))
  expect(follow).not.toHaveBeenCalled()
  expect(screen.getByText('Компетенция')).toBeVisible()
  await user.click(document.body)
  expect(screen.queryByText('Компетенция')).toBeNull()
})

it('открывает справку клавишами, обрабатывает действие и закрывает Escape', async () => {
  const user = userEvent.setup({ delay: null })
  const action = vi.fn()
  render(<InfoTooltip title="Как заполнить?" type="question" size="large" pointer="topLeft"
    body={[{ subtitle: 'Описание', text: ['Опишите цель'] }]} importantText="Обязательно"
    greenButtonText="Подробнее" onClickGreenButtonText={action}
  />)
  const trigger = screen.getByRole('button', { name: 'Как заполнить?' })
  trigger.focus()
  await user.keyboard('{Enter}')
  await waitFor(() => expect(trigger).toHaveAttribute('aria-expanded', 'true'))
  expect(screen.getByText('Обязательно')).toBeInTheDocument()
  await user.click(screen.getByText('Подробнее'))
  expect(action).toHaveBeenCalledOnce()
  trigger.focus()
  await user.keyboard('{Escape}')
  await waitFor(() => expect(screen.queryByText('Опишите цель')).toBeNull())
  expect(trigger).toHaveAttribute('aria-expanded', 'false')
})
