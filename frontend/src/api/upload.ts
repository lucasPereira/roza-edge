import ignore, { type Ignore } from "ignore"
import { requestError } from "./client"

export interface Progress {
  operation: string
  completed: number | null
  total: number | null
}

interface IgnoreScope {
  prefix: string
  rules: Ignore
}

function excluded(path: string, scopes: IgnoreScope[]) {
  for (const { prefix, rules } of scopes) {
    const match = rules.test(path.slice(prefix.length))
    if (match.ignored || match.unignored) return match.ignored
  }
  return false
}

function childScopes(directory: string, scopes: IgnoreScope[]) {
  // A nearer rule can restore a directory. Prevent ancestor matchers from
  // excluding its children solely because they consider that parent ignored.
  return scopes.map(scope => {
    const relative = directory.slice(scope.prefix.length)
    if (!scope.rules.ignores(relative)) return scope
    const literal = relative.replace(/[\\*?[\]]/g, "\\$&")
    const rules = ignore({ ignorecase: false }).add(scope.rules).add({ pattern: "!/" + literal })
    return { prefix: scope.prefix, rules }
  })
}

async function readRules(handle: FileSystemFileHandle, prefix: string) {
  try {
    const file = await handle.getFile()
    const patterns = (await file.text()).replace(/\r\n?/g, "\n")
    const rules = ignore({ ignorecase: false }).add(patterns)
    return { file, rules }
  } catch {
    throw new Error(`Unable to read ${prefix}.gitignore. Check the file permissions and try again.`)
  }
}

export async function folderData(root: FileSystemDirectoryHandle, onFile: (count: number) => void) {
  if (root.name === ".git") throw new Error("Select the project folder instead of its .git directory.")
  const paths: string[] = []
  const body = new FormData()
  body.set("directoryName", root.name)
  let included = 0

  async function visit(directory: FileSystemDirectoryHandle, prefix: string, inherited: IgnoreScope[]) {
    // Directory entries can arrive in any order. Read the rules before opening other files.
    const entries: (FileSystemFileHandle | FileSystemDirectoryHandle)[] = []
    let local: Awaited<ReturnType<typeof readRules>> | undefined
    for await (const entry of directory.values()) {
      if (entry.name === ".git") continue
      if (entry.name === ".gitignore" && entry.kind === "file") local = await readRules(entry, prefix)
      entries.push(entry)
    }

    const scopes = local ? [{ prefix, rules: local.rules }, ...inherited] : inherited
    for (const entry of entries) {
      const path = prefix + entry.name
      if (entry.kind === "directory") {
        const child = path + "/"
        if (!excluded(child, scopes)) await visit(entry, child, childScopes(child, scopes))
        continue
      }
      const ignored = excluded(path, scopes)
      // The backend needs the same rules even when the rules file itself is excluded.
      const rulesFile = entry.name === ".gitignore" ? local?.file : undefined
      if (ignored && !rulesFile) continue
      body.append("files", rulesFile ?? await entry.getFile(), String(paths.length))
      paths.push(path)
      if (!ignored) onFile(++included)
    }
  }

  await visit(root, "", [])
  body.set("paths", JSON.stringify(paths))
  return body
}

export async function loadFolder(
  id: string, folder: FileSystemDirectoryHandle, report: (progress: Progress) => void, restartOf?: string,
) {
  const operation = "Reading folder"
  report({ operation, completed: 0, total: null })
  const body = await folderData(folder, (count) => {
    if (count % 50 === 0) report({ operation, completed: count, total: null })
  })

  // Fetch does not expose upload progress. Send the files without converting their bytes to text.
  await new Promise<void>((resolve, reject) => {
    const request = new XMLHttpRequest()
    const query = restartOf ? `?${new URLSearchParams({ restartOf })}` : ""
    request.open("POST", `/api/refactorings/${encodeURIComponent(id)}/loading/upload${query}`)
    request.responseType = "json"
    request.upload.onprogress = ({ loaded, total, lengthComputable }) => {
      report({ operation: "Uploading project", completed: loaded, total: lengthComputable ? total : null })
    }
    request.upload.onload = () => {
      report({ operation: "Saving uploaded files", completed: null, total: null })
    }
    request.onerror = () => reject(new Error("The upload was interrupted. Check your connection and try again."))
    request.onload = () => {
      if (request.status === 202) resolve()
      else reject(requestError(request.response, request.status))
    }
    request.send(body)
  })
}
