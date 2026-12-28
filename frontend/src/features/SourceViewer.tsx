import { useEffect, useRef } from "react"
import { editor, Uri } from "monaco-editor/esm/vs/editor/editor.api.js"
import EditorWorker from "monaco-editor/esm/vs/editor/editor.worker.js?worker"
import "monaco-editor/esm/vs/editor/contrib/find/browser/findController.js"
import "monaco-editor/esm/vs/editor/contrib/folding/browser/folding.js"
import "monaco-editor/esm/vs/editor/contrib/bracketMatching/browser/bracketMatching.js"
import "monaco-editor/esm/vs/basic-languages/java/java.contribution.js"
import "monaco-editor/esm/vs/basic-languages/kotlin/kotlin.contribution.js"
import "monaco-editor/esm/vs/basic-languages/xml/xml.contribution.js"
import "monaco-editor/esm/vs/basic-languages/markdown/markdown.contribution.js"
import "monaco-editor/esm/vs/basic-languages/yaml/yaml.contribution.js"
import "monaco-editor/esm/vs/basic-languages/typescript/typescript.contribution.js"
import "monaco-editor/esm/vs/basic-languages/javascript/javascript.contribution.js"
import "monaco-editor/esm/vs/basic-languages/shell/shell.contribution.js"

self.MonacoEnvironment = { getWorker: () => new EditorWorker() }

export default function SourceViewer({ path, text }: { path: string; text: string }) {
  const container = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!container.current) return
    const model = editor.createModel(text, undefined, Uri.file(`/${path}`))
    const viewer = editor.create(container.current, {
      model,
      ariaLabel: path,
      theme: "vs",
      readOnly: true,
      domReadOnly: true,
      automaticLayout: true,
      minimap: { enabled: false },
      scrollBeyondLastLine: false,
      renderLineHighlight: "none",
      fontFamily: '"Geist Mono Variable", monospace',
      fontSize: 13,
      lineHeight: 21,
      lineNumbersMinChars: 3,
      padding: { top: 12 },
      links: false,
    })

    return () => {
      viewer.dispose()
      model.dispose()
    }
  }, [path, text])

  return <div ref={container} className="min-h-0 flex-1 overflow-hidden" />
}
