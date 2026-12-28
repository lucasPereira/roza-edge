import { lazy, Suspense, useEffect, useMemo, useState } from "react"
import { useQuery, useQueryClient } from "@tanstack/react-query"
import { ChevronRight, FileCode2, FileText, Folder, FolderOpen, GitBranch, LockKeyhole } from "lucide-react"
import { getFile, RequestError, type LoadingResult } from "@/api/client"
import { Busy, Problem } from "@/components/layout"

const Editor = lazy(() => import("./SourceViewer"))

type Entry = { name: string; path: string; children?: Map<string, Entry> }

function buildTree(files: LoadingResult["files"]) {
  const root = new Map<string, Entry>()
  for (const { path } of files) {
    const parts = path.split("/")
    let level = root
    for (const [i, name] of parts.entries()) {
      if (i === parts.length - 1) {
        level.set(name, { name, path })
      } else {
        let children = level.get(name)?.children
        if (!children) {
          children = new Map()
          level.set(name, { name, path: parts.slice(0, i + 1).join("/"), children })
        }
        level = children
      }
    }
  }
  return root
}

interface TreeProps {
  entries: Map<string, Entry>
  depth?: number
  selected?: string
  select: (path: string) => void
}

function Tree({ entries, depth = 0, selected, select }: TreeProps) {
  const [expanded, setExpanded] = useState(new Set<string>())
  const rows = useMemo(() => Array.from(entries.values()).sort((a, b) =>
    Number(!!b.children) - Number(!!a.children) || a.name.localeCompare(b.name)), [entries])

  function toggle(path: string) {
    const next = new Set(expanded)
    if (!next.delete(path)) next.add(path)
    setExpanded(next)
  }

  return (
    <ul>
      {rows.map(({ name, path, children }) => {
        const open = expanded.has(path)
        const Icon = children ? (open ? FolderOpen : Folder) : FileText
        return (
          <li key={path}>
            <button
              aria-expanded={children ? open : undefined} aria-current={path === selected ? "true" : undefined}
              onClick={() => children ? toggle(path) : select(path)} title={path}
              className="flex h-8 w-full items-center gap-1.5 rounded-md px-2 text-[13px] hover:bg-muted aria-[current=true]:bg-accent aria-[current=true]:text-primary [&>svg]:shrink-0"
            >
              {children && <ChevronRight size={13} className={open ? "rotate-90" : ""} />}
              <Icon size={15} className={children ? "text-primary" : "ml-[19px] text-muted-foreground"} />
              <span className="truncate whitespace-pre">{name}</span>
            </button>
            {children && open && (
              <div className={depth < 7 ? "ml-2 border-l pl-1" : undefined}>
                <Tree entries={children} depth={depth + 1} selected={selected} select={select} />
              </div>
            )}
          </li>
        )
      })}
    </ul>
  )
}

function Preview({ id, path, completedAt }: { id: string; path: string; completedAt: string }) {
  const client = useQueryClient()
  const file = useQuery({
    queryKey: ["refactoring", id, "file", completedAt, path],
    queryFn: ({ signal }) => getFile(id, path, completedAt, signal),
    staleTime: Infinity,
    gcTime: 30_000,
    retry: false,
  })
  useEffect(() => {
    if (file.error instanceof RequestError && file.error.status === 409) {
      void client.invalidateQueries({ queryKey: ["refactoring", id, "loading"] })
    }
  }, [client, file.error, id])

  if (file.isPending) return <Busy>Opening file…</Busy>
  if (file.error) return <div className="p-4"><Problem error={file.error} /></div>
  return (
    <Suspense fallback={<Busy>Opening source viewer…</Busy>}>
      <Editor path={path} text={file.data} />
    </Suspense>
  )
}

export function ProjectView({ id, result }: { id: string; result: LoadingResult }) {
  const [selected, select] = useState<string>()
  const entries = useMemo(() => buildTree(result.files), [result.files])
  const { source, files } = result
  const git = source.type === "GIT"
  const SourceIcon = git ? GitBranch : FolderOpen

  return (
    <>
      <dl className="mb-6 flex flex-wrap items-start gap-x-8 gap-y-4 rounded-xl border bg-white p-5 text-sm shadow-xs [&_dt]:mb-1 [&_dt]:text-xs [&_dt]:text-muted-foreground [&_dd]:font-medium">
        <div className="min-w-0 flex-auto">
          <dt>{git ? "Git repository" : "Project folder"}</dt>
          <dd className="flex items-center gap-2 wrap-anywhere">
            <SourceIcon className="size-4 shrink-0 text-primary" />{git ? source.repository : source.directoryName}
          </dd>
        </div>
        {git && (
          <>
            <div className="min-w-0"><dt>Revision</dt><dd className="wrap-anywhere">{source.revision}</dd></div>
            <div><dt>Resolved commit</dt><dd title={source.resolvedCommit ?? undefined} className="font-mono">{source.resolvedCommit?.slice(0, 12)}</dd></div>
          </>
        )}
        <div><dt>Files</dt><dd>{files.length.toLocaleString()}</dd></div>
      </dl>
      <section className="grid grid-cols-1 overflow-hidden rounded-xl border bg-white shadow-xs lg:h-[max(450px,calc(100dvh-320px))] lg:grid-cols-[clamp(15rem,31%,22rem)_minmax(0,1fr)]">
        <div className="flex max-h-72 min-h-0 min-w-0 flex-col border-b lg:max-h-none lg:border-r lg:border-b-0">
          <h2 className="border-b bg-muted/50 px-4 py-3 text-sm font-medium">Project files</h2>
          <div className="overflow-auto p-2">
            {files.length
              ? <Tree entries={entries} selected={selected} select={select} />
              : <p className="p-2 text-sm text-muted-foreground">This project is empty.</p>}
          </div>
        </div>
        <div className="flex h-[55dvh] min-w-0 flex-col lg:h-auto lg:min-h-0">
          <div className="flex shrink-0 items-center justify-between gap-2 border-b bg-muted/50 px-4 py-3 text-sm">
            <span title={selected} className="truncate">
              <span className="lg:hidden">{selected?.split("/").pop() ?? "Source viewer"}</span>
              <span className="hidden lg:inline">{selected ?? "Source viewer"}</span>
            </span>
            <span className="flex shrink-0 items-center gap-1.5 text-xs text-muted-foreground"><LockKeyhole size={12} />Read-only</span>
          </div>
          {selected ? <Preview id={id} path={selected} completedAt={result.completedAt} /> : (
            <div className="flex flex-1 flex-col items-center justify-center gap-3 p-6 text-center text-sm text-muted-foreground">
              <FileCode2 size={32} strokeWidth={1.25} />{files.length ? "Select a file to view its contents." : "No files to preview."}
            </div>
          )}
        </div>
      </section>
    </>
  )
}
