import ts from 'typescript'
import { describe, expect, it } from 'vitest'
import { dependencyCycles, dependencyViolation, moduleEdges } from './check-fsd.js'

describe('FSD module edges', () => {
  it('reads static imports, re-exports and literal dynamic imports', () => {
    const source = ts.createSourceFile('module.ts', `
      import './setup'
      import { query } from '@/entities/project'
      export { buildRoute } from '@/shared/config'
      export * from './api'
      const page = import('./page')
    `, ts.ScriptTarget.Latest)

    expect(moduleEdges(source).map(({ specifier }) => specifier.text)).toEqual([
      './setup', '@/entities/project', '@/shared/config', './api', './page'
    ])
  })

  it('distinguishes erased type-only dependencies', () => {
    const source = ts.createSourceFile('module.ts', `
      import type { Item } from './model'
      export type { Project } from './project'
      type User = import('./user').User
      export { view } from './ui'
    `, ts.ScriptTarget.Latest)

    expect(moduleEdges(source).map(({ specifier, typeOnly }) => [specifier.text, typeOnly])).toEqual([
      ['./model', true], ['./project', true], ['./user', true], ['./ui', false]
    ])
  })
})

describe('FSD dependency rules', () => {
  it.each([
    ['features/filter/ui/Filter.tsx', 'features/filter/model/store.ts'],
    ['app/router/index.tsx', 'app/providers/index.tsx'],
    ['pages/catalog/ui/Catalog.tsx', 'features/filter/index.ts'],
    ['widgets/header/ui/Header.tsx', 'shared/config/index.ts'],
    ['widgets/header/ui/Header.tsx', 'shared/ui/skeleton/index.ts'],
    ['shared/ui/popup-menu/PopupMenu.tsx', 'shared/ui/buttons/Buttons.tsx']
  ])('allows %s to import %s', (from, to) => {
    expect(dependencyViolation(from, to, false)).toBeUndefined()
  })

  it.each([
    ['shared/ui/Toggle.tsx', 'features/filter/index.ts', 'layer'],
    ['entities/user/model/types.ts', 'widgets/header/index.ts', 'layer'],
    ['pages/catalog/ui/Catalog.tsx', 'pages/create-project/index.ts', 'slice'],
    ['widgets/header/ui/Header.tsx', 'entities/project/model/types.ts', 'public-api'],
    ['app/router/index.tsx', 'pages/catalog/ui/index.ts', 'public-api'],
    ['widgets/header/ui/Header.tsx', 'shared/ui/skeleton/Skeleton.tsx', 'public-api'],
    ['shared/ui/popup-menu/PopupMenu.tsx', 'shared/lib/hooks/useClickOutside.ts', 'public-api'],
    ['app/router/index.tsx', 'shared/index.ts', 'public-api']
  ])('flags %s importing %s as %s', (from, to, rule) => {
    expect(dependencyViolation(from, to, false)?.rule).toBe(rule)
  })

  it('permits direct Shared asset imports while preserving layer direction', () => {
    expect(dependencyViolation('pages/catalog/ui/Catalog.tsx', 'shared/assets/logo.svg', true))
      .toBeUndefined()
    expect(dependencyViolation('shared/ui/Button.tsx', 'features/filter/ui/filter.svg', true)?.rule)
      .toBe('layer')
  })

  it('limits an entity cross-reference API to its named consumer', () => {
    const crossReference = 'entities/user/@x/project.ts'
    expect(dependencyViolation('entities/project/model/types.ts', crossReference, false))
      .toBeUndefined()
    expect(dependencyViolation('entities/draft/model/types.ts', crossReference, false)?.rule)
      .toBe('cross-api')
    expect(dependencyViolation('entities/user/model/types.ts', crossReference, false)?.rule)
      .toBe('cross-api')
    expect(dependencyViolation('pages/catalog/ui/Catalog.tsx', crossReference, false)?.rule)
      .toBe('cross-api')
    expect(dependencyViolation('entities/project/model/types.ts', 'entities/user/index.ts', false)?.rule)
      .toBe('slice')
  })
})

describe('FSD runtime cycles', () => {
  it('reports a cycle through a barrel without including the incoming edge', () => {
    const graph = new Map([
      ['app', ['index']],
      ['index', ['model', 'ui']],
      ['model', ['ui']],
      ['ui', ['index']]
    ])

    expect(dependencyCycles(graph)).toEqual([['index', 'model', 'ui', 'index']])
  })

  it('allows independent modules to share an acyclic dependency', () => {
    const graph = new Map([
      ['first', ['shared']],
      ['second', ['shared']],
      ['shared', []]
    ])

    expect(dependencyCycles(graph)).toEqual([])
  })
})
