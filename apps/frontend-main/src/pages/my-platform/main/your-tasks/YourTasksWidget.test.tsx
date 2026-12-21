// @vitest-environment jsdom
import '@testing-library/jest-dom/vitest'
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { YourTasksWidget } from './YourTasksWidget'

afterEach(() => {
  cleanup()
  vi.useRealTimers()
})

it('в задачах показывает обратный отсчёт на ближайшую неделю только до незавершённых сроков', () => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date(2028, 1, 23, 12))
  render(<YourTasksWidget data={[
    { type: 'keyPoint', title: 'Показ', deadline: '2028-03-01' },
    { type: 'keyPoint', title: 'Отчёт', status: 'completed', number: 2, deadline: '2028-02-26' },
    { type: 'completedStage', title: 'Знакомство', progressSteps: 3, progressCurrentStep: 3, deadline: '2028-02-24' },
    { type: 'currentStage', title: 'Сборка', progressSteps: 100, progressCurrentStep: 25, unitType: 'percent', deadline: '2028-02-24' },
    { type: 'upcomingStage', title: 'Защита', progressSteps: 3, progressCurrentStep: 0, deadline: '2028-03-02' }
  ]} />)
  const task = (title: string) => within(screen.getByText(title).closest('li')!)
  expect(task('Показ').getByText('через 7 дней')).toBeVisible()
  expect(task('Отчёт').getByText('Завершено')).toBeVisible()
  expect(task('Сборка').getByText('25/100 %')).toBeVisible()
  expect(task('Сборка').getByText('через 1 день')).toBeVisible()
  expect(task('Знакомство').getByText('Завершенный этап')).toBeVisible()
  expect(task('Защита').getByText(/2 марта 2028/)).toBeVisible()
  expect(screen.getAllByText(/^через /)).toHaveLength(2)
})

it('после последнего шага этапа выводит результат на месте ссылки на все шаги', () => {
  const stage = { type: 'currentStage', title: 'Сборка', progressSteps: 3, extra: 'all' } as const
  const { rerender } = render(<YourTasksWidget data={[{ ...stage, progressCurrentStep: 2 }]} />)
  expect(screen.getByRole('link')).toBeVisible()
  expect(screen.queryByText('Выполнен')).not.toBeInTheDocument()
  rerender(<YourTasksWidget data={[{ ...stage, progressCurrentStep: 3 }]} />)
  expect(screen.getByText('Выполнен')).toBeVisible()
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
})
