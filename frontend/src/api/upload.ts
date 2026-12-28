import { requestError } from "./client"

export interface Progress {
  operation: string
  completed: number | null
  total: number | null
}

export async function folderData(root: FileSystemDirectoryHandle, onFile: (count: number) => void) {
  const paths: string[] = []
  const body = new FormData()
  body.set("directoryName", root.name)

  async function visit(directory: FileSystemDirectoryHandle, prefix: string) {
    for await (const entry of directory.values()) {
      const path = prefix + entry.name
      if (entry.kind === "directory") {
        await visit(entry, path + "/")
      } else {
        const file = await entry.getFile()
        body.append("files", file, String(paths.length))
        paths.push(path)
        onFile(paths.length)
      }
    }
  }

  await visit(root, "")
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
