import path from 'node:path'
import { fileURLToPath } from 'node:url'
import ts from 'typescript'

const projectRoot = fileURLToPath(new URL('..', import.meta.url))
const sourceRoot = path.join(projectRoot, 'src')
const configPath = path.join(projectRoot, 'tsconfig.app.json')
const layerOrder = ['shared', 'entities', 'features', 'widgets', 'pages', 'processes', 'app']
const codeExtensions = ['.ts', '.tsx', '.mts', '.cts', '.js', '.jsx', '.mjs', '.cjs']
const publicEntry = /^index\.(?:[cm]?[jt]s|[jt]sx)$/

function readCompilerOptions() {
  const config = ts.readConfigFile(configPath, ts.sys.readFile)
  if (config.error) {
    throw new Error(ts.flattenDiagnosticMessageText(config.error.messageText, '\n'))
  }

  return ts.parseJsonConfigFileContent(config.config, ts.sys, projectRoot).options
}

function srcRelative(file) {
  return path.relative(sourceRoot, file).split(path.sep).join('/')
}

export function moduleEdges(sourceFile) {
  const edges = []

  function add(specifier, typeOnly = false) {
    if (specifier && ts.isStringLiteralLike(specifier)) {
      edges.push({ specifier, typeOnly })
    }
  }

  function visit(node) {
    if (ts.isImportDeclaration(node)) {
      add(node.moduleSpecifier, node.importClause?.isTypeOnly)
    } else if (ts.isExportDeclaration(node)) {
      add(node.moduleSpecifier, node.isTypeOnly)
    } else if (ts.isImportEqualsDeclaration(node) && ts.isExternalModuleReference(node.moduleReference)) {
      add(node.moduleReference.expression, node.isTypeOnly)
    } else if (ts.isImportTypeNode(node) && ts.isLiteralTypeNode(node.argument)) {
      add(node.argument.literal, true)
    } else if (ts.isCallExpression(node)) {
      const { expression } = node
      if (expression.kind === ts.SyntaxKind.ImportKeyword ||
          (ts.isIdentifier(expression) && expression.text === 'require')) {
        add(node.arguments[0])
      }
    }

    ts.forEachChild(node, visit)
  }

  visit(sourceFile)
  return edges
}

export function dependencyViolation(from, to, isAsset) {
  const [fromLayer, fromSlice] = from.split('/')
  const [toLayer, toSlice, ...targetPath] = to.split('/')
  const fromRank = layerOrder.indexOf(fromLayer)
  const toRank = layerOrder.indexOf(toLayer)
  if (fromRank === -1 || toRank === -1) return

  if (fromRank < toRank) {
    return { rule: 'layer', message: `${fromLayer} cannot import from ${toLayer}` }
  }

  // Shared and App have segments with different responsibilities, not slices.
  const sameLayer = fromLayer === toLayer
  if (toLayer === 'shared') {
    if ((sameLayer && fromSlice === toSlice) || isAsset ||
        (targetPath.length > 0 && publicEntry.test(targetPath.at(-1)))) return
    return { rule: 'public-api', message: 'Import from a shared segment or component entrypoint' }
  }

  if (targetPath[0] === '@x') {
    if (sameLayer && toLayer === 'entities' && targetPath.length === 2 &&
        targetPath[1].replace(/\.[cm]?[jt]sx?$/, '') === fromSlice) {
      return
    }
    return { rule: 'cross-api', message: 'An entity cross-reference is reserved for its named consuming entity' }
  }

  if (toLayer === 'app' || (sameLayer && fromSlice === toSlice)) return

  if (sameLayer) {
    return { rule: 'slice', message: `${fromLayer}/${fromSlice} cannot import from ${toLayer}/${toSlice}` }
  }

  if (targetPath.length !== 1 || !publicEntry.test(targetPath[0])) {
    return { rule: 'public-api', message: `Import from the ${toLayer}/${toSlice} entrypoint` }
  }
}

export function dependencyCycles(graph) {
  const visiting = new Set()
  const visited = new Set()
  const stack = []
  const cycles = []

  function visit(module) {
    if (visited.has(module)) return
    if (visiting.has(module)) {
      cycles.push([...stack.slice(stack.indexOf(module)), module])
      return
    }

    visiting.add(module)
    stack.push(module)
    for (const dependency of graph.get(module)) visit(dependency)
    stack.pop()
    visiting.delete(module)
    visited.add(module)
  }

  for (const module of graph.keys()) visit(module)
  return cycles
}

function audit() {
  const options = readCompilerOptions()
  const canonicalFileName = ts.sys.useCaseSensitiveFileNames ? file => file : file => file.toLowerCase()
  const resolutionCache = ts.createModuleResolutionCache(projectRoot, canonicalFileName, options)
  const files = ts.sys.readDirectory(sourceRoot, codeExtensions).sort()
  const graph = new Map(files.map(file => [srcRelative(file), new Set()]))
  const issues = []

  for (const file of files) {
    const from = srcRelative(file)
    const sourceText = ts.sys.readFile(file)
    if (sourceText === undefined) throw new Error(`Could not read src/${from}`)
    const sourceFile = ts.createSourceFile(file, sourceText, ts.ScriptTarget.Latest, true)

    for (const { specifier, typeOnly } of moduleEdges(sourceFile)) {
      // Vite suffixes such as ?react select an asset loader, but preserve the asset's layer.
      const [modulePath] = specifier.text.split(/[?#]/)
      const importPath = modulePath.startsWith('/src/') ? `@/${modulePath.slice(5)}` : modulePath
      const resolved = ts.resolveModuleName(importPath, file, options, ts.sys, resolutionCache).resolvedModule
      const localPath = resolveLocalPath(importPath, file)
      const targetFile = resolved?.resolvedFileName ?? (localPath && ts.sys.fileExists(localPath) ? localPath : undefined)
      if (!targetFile) {
        if (localPath) {
          const { line, character } = sourceFile.getLineAndCharacterOfPosition(specifier.getStart(sourceFile))
          issues.push(`src/${from}:${line + 1}:${character + 1} [unresolved] Cannot resolve local import (${specifier.text})`)
        }
        continue
      }
      const to = srcRelative(targetFile)
      const isAsset = !codeExtensions.includes(path.extname(targetFile))
      const issue = dependencyViolation(from, to, isAsset)

      if (issue) {
        const { line, character } = sourceFile.getLineAndCharacterOfPosition(specifier.getStart(sourceFile))
        issues.push(`src/${from}:${line + 1}:${character + 1} [${issue.rule}] ${issue.message} (${specifier.text})`)
      }
      if (!typeOnly && graph.has(to)) graph.get(from).add(to)
    }
  }

  for (const cycle of dependencyCycles(graph)) {
    issues.push(`[cycle] ${cycle.join(' -> ')}`)
  }

  if (issues.length > 0) {
    console.error(issues.join('\n'))
    console.error(`\nFound ${issues.length} FSD architecture problems.`)
    process.exitCode = 1
  } else {
    console.log(`FSD architecture check passed (${files.length} source files).`)
  }
}

function resolveLocalPath(importPath, importer) {
  if (importPath.startsWith('@/')) {
    return path.resolve(sourceRoot, importPath.slice(2))
  } else if (importPath.startsWith('./') || importPath.startsWith('../')) {
    return path.resolve(path.dirname(importer), importPath)
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  audit()
}
