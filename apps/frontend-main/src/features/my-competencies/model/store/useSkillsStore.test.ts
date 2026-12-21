import { beforeEach, describe, expect, it } from 'vitest'
import { useSkillsStore } from './useSkillsStore'

const design = { id: 'design', name: 'Дизайн', roleTypeId: 'designer' }
const prototype = { id: 'prototype', name: 'Прототипирование', roleTypeId: 'designer' }
const programming = { id: 'programming', name: 'Программирование', roleTypeId: 'developer' }
const original = [{ roleTypeId: 'designer', roleTypeName: 'Дизайнер', skills: [design] }]

beforeEach(() => {
  useSkillsStore.setState(useSkillsStore.getInitialState(), true)
  const store = useSkillsStore.getState()
  store.setInitialData(original)
  store.setGlobalSkills([design, prototype, programming])
})

describe('editing competencies', () => {
  it('offers unselected skills for the current competency and adds each skill once', () => {
    const store = useSkillsStore.getState()
    store.startEditing()
    store.setPopoverOpenFor('designer')
    store.getSkillsForCompetence('designer')

    expect(useSkillsStore.getState().currentFullSkills).toEqual([prototype])
    store.addSkill(prototype)
    store.addSkill(prototype)
    expect(useSkillsStore.getState()).toMatchObject({
      draftData: [{ skills: [design, prototype] }], currentFullSkills: [], hasChanges: true,
    })

    store.removeSkill('designer', prototype.id)
    expect(useSkillsStore.getState()).toMatchObject({
      draftData: original, currentFullSkills: [prototype], hasChanges: false,
    })
  })

  it('keeps existing skills when changing selected competencies and restores the saved version on cancel', () => {
    const store = useSkillsStore.getState()
    store.startEditing()
    store.setCompetencies([{ id: 'designer', name: 'Дизайнер' }, { id: 'developer', name: 'Разработчик' }])

    expect(useSkillsStore.getState().draftData).toEqual([
      original[0], { roleTypeId: 'developer', roleTypeName: 'Разработчик', skills: [] },
    ])
    store.cancelEditing()
    expect(useSkillsStore.getState()).toMatchObject({ draftData: original, isEditing: false, hasChanges: false })
  })

  it('makes successfully saved changes the baseline for the next edit', () => {
    const store = useSkillsStore.getState()
    store.startEditing()
    store.removeCompetency('designer')
    store.saveChanges()
    store.startEditing()
    store.addCompetency('developer', 'Разработчик')
    store.cancelEditing()

    expect(useSkillsStore.getState()).toMatchObject({ originalData: [], draftData: [], hasChanges: false })
  })
})
