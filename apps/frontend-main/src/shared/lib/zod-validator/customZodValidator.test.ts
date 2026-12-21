import { describe, expect, it } from 'vitest'
import { z } from 'zod'
import { customZodValidator } from './customZodValidator'

describe('Zod form validation', () => {
  const validator = customZodValidator()

  it('returns the first schema issue or undefined for valid input', () => {
    const schema = z.object({ title: z.string().min(2, 'Введите заголовок'), year: z.number().min(2000) })
    expect(validator.validate({ title: '', year: 1999 }, schema)).toBe('Введите заголовок')
    expect(validator.validate({ title: 'Проект', year: 2026 }, schema)).toBeUndefined()
  })

  it('waits for asynchronous refinements', async () => {
    const schema = z.string().refine(value => Promise.resolve(value === 'ok'), 'Неверное значение')
    await expect(validator.validateAsync('bad', schema)).resolves.toBe('Неверное значение')
    await expect(validator.validateAsync('ok', schema)).resolves.toBeUndefined()
  })
})
