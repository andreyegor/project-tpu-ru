import base from '@tpu/eslint-config'
import { defineConfig } from 'eslint/config'

export default defineConfig([
  base,
  { languageOptions: { parserOptions: { ecmaVersion: 2020 } } }
])
