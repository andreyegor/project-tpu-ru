import base from '@tpu/eslint-config'
import { defineConfig, globalIgnores } from 'eslint/config'
import fsdPlugin from 'eslint-plugin-fsd-lint'

export default defineConfig([
  base,
  globalIgnores(['.agents/**']),
  fsdPlugin.configs.strict
])
