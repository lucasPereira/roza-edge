import { useState } from "react"
import { ArrowRight, CircleCheck, Folder, FolderOpen, GitBranch } from "lucide-react"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { Problem } from "@/components/layout"

export type Source = { type: "FILE_SYSTEM"; folder: FileSystemDirectoryHandle }
  | { type: "GIT"; repository: string; revision: string }

function acceptsGit(value: string) {
  try {
    const uri = new URL(value)
    return uri.protocol === "https:" && !uri.username && !uri.password
  } catch {
    return false
  }
}

interface SourceFormProps {
  initial?: Source
  submit: (source: Source) => void
  cancel?: () => void
}

export function SourceForm({ initial, submit, cancel }: SourceFormProps) {
  const [type, setType] = useState(initial?.type ?? "FILE_SYSTEM")
  const [folder, setFolder] = useState(initial?.type === "FILE_SYSTEM" ? initial.folder : undefined)
  const [repository, setRepository] = useState(initial?.type === "GIT" ? initial.repository : "")
  const [revision, setRevision] = useState(initial?.type === "GIT" ? initial.revision : "")
  const [pickerError, setPickerError] = useState<Error>()
  const pickerAvailable = typeof window.showDirectoryPicker === "function"
  const valid = type === "GIT" ? acceptsGit(repository.trim()) : !!folder

  async function chooseFolder() {
    setPickerError(undefined)
    try {
      setFolder(await window.showDirectoryPicker({ mode: "read" }))
    } catch (error) {
      if (error instanceof DOMException && error.name === "AbortError") return
      setPickerError(new Error("Unable to open this folder. Check access permissions or choose another folder."))
    }
  }

  return (
    <form className="max-w-2xl overflow-hidden rounded-xl border bg-white shadow-xs" onSubmit={(event) => {
      event.preventDefault()
      if (!valid) return
      if (type === "GIT") submit({ type, repository: repository.trim(), revision: revision.trim() })
      else if (folder) submit({ type, folder })
    }}>
      <div className="grid gap-6 p-5 sm:p-7">
        <fieldset>
          <legend className="mb-3 text-base font-semibold tracking-tight">Project source</legend>
          {cancel && (
            <p className="mb-4 text-sm text-muted-foreground">
              A successful load will replace the saved project in this refactoring.
            </p>
          )}
          <div className="grid grid-cols-2 gap-3">
            {([
              { value: "FILE_SYSTEM", name: "File system", Icon: Folder },
              { value: "GIT", name: "Git", Icon: GitBranch },
            ] as const).map(({ value, name, Icon }) => (
              <label key={value} className="relative flex cursor-pointer items-center gap-2 rounded-lg border p-3 text-sm font-medium hover:bg-muted has-checked:border-primary has-checked:bg-accent/70 has-checked:text-primary has-focus-visible:ring-2 has-focus-visible:ring-ring has-focus-visible:ring-offset-2 sm:gap-3 sm:p-4">
                <input type="radio" name="source" value={value} checked={type === value}
                  onChange={() => setType(value)} className="absolute inset-0 size-full cursor-pointer opacity-0" />
                <Icon className="size-[18px]" />{name}
                {type === value
                  ? <CircleCheck className="ml-auto size-4 fill-primary text-white" />
                  : <span className="ml-auto size-3.5 rounded-full border border-input" />}
              </label>
            ))}
          </div>
        </fieldset>
        {type === "FILE_SYSTEM" ? (
          <>
            <div>
              <p className="mb-2 text-sm font-medium">Project folder</p>
              {pickerAvailable ? (
                <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-dashed border-input bg-background p-4">
                  <span className="flex min-w-0 flex-1 items-center gap-2 text-sm wrap-anywhere">
                    <FolderOpen className="size-5 shrink-0 text-primary" />
                    {folder ? folder.name : <span className="text-muted-foreground">No folder selected</span>}
                  </span>
                  <Button type="button" variant="outline" onClick={chooseFolder}>{folder ? "Change folder" : "Choose folder"}</Button>
                </div>
              ) : (
                <p className="text-sm text-muted-foreground">Direct folder access requires a compatible browser, such as Chrome or Edge, on localhost or HTTPS.</p>
              )}
              <p className="mt-2 text-xs leading-5 text-muted-foreground">
                Loading skips Git metadata and files excluded by <code>.gitignore</code> rules.
                All consulted <code>.gitignore</code> files are uploaded. Check for secrets before continuing.
              </p>
            </div>
            {pickerError && <Problem error={pickerError} />}
          </>
        ) : (
          <>
            <div>
              <label htmlFor="repository" className="mb-2 block text-sm font-medium">Repository URL</label>
              <Input id="repository" type="url" required placeholder="https://github.com/owner/project.git"
                value={repository} onChange={(e) => setRepository(e.target.value)} />
              <p className="mt-2 text-xs text-muted-foreground">Use a public HTTPS repository without credentials.</p>
            </div>
            <div>
              <label htmlFor="revision" className="mb-2 block text-sm font-medium">Revision <span className="font-normal text-muted-foreground">(optional)</span></label>
              <Input id="revision" value={revision} onChange={(e) => setRevision(e.target.value)} placeholder="HEAD" />
              <p className="mt-2 text-xs text-muted-foreground">Specify a branch, tag or commit, or leave blank for the default branch.</p>
            </div>
          </>
        )}
      </div>
      <div className="flex flex-wrap justify-end gap-2 border-t bg-background/50 px-5 py-4 sm:px-7">
        {cancel && <Button type="button" variant="outline" onClick={cancel}>Cancel</Button>}
        <Button type="submit" disabled={!valid}>Load project <ArrowRight /></Button>
      </div>
    </form>
  )
}
