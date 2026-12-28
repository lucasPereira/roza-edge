import { useState } from "react"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"
import { CircleAlert, RotateCcw } from "lucide-react"
import { getLoading, loadGit, RequestError, type LoadingStatus } from "@/api/client"
import { loadFolder, type Progress } from "@/api/upload"
import { Busy, Problem } from "@/components/layout"
import { Button } from "@/components/ui/button"
import { SourceForm, type Source } from "./SourceForm"
import { ProjectView } from "./ProjectView"

const states = {
  PENDING: { label: "Pending", className: "bg-muted text-muted-foreground" },
  RUNNING: { label: "Running", className: "bg-sky-50 text-sky-800" },
  FAILED: { label: "Failed", className: "bg-rose-50 text-destructive" },
  COMPLETED: { label: "Completed", className: "bg-accent text-primary" },
}

type LoadingView =
  | { mode: "edit"; initial?: Source; restartOf?: string }
  | { mode: "saved"; restartOf: string }

export function Loading({ id }: { id: string }) {
  const client = useQueryClient()
  const [view, setView] = useState<LoadingView>()
  const [progress, setProgress] = useState<Progress>()
  const queryKey = ["refactoring", id, "loading"]
  const loading = useQuery({
    queryKey,
    queryFn: ({ signal }) => getLoading(id, signal),
    refetchInterval: query => query.state.data?.status === "RUNNING" ? 500 : false,
  })
  const start = useMutation({
    onMutate: () => loading.data,
    mutationFn: ({ source, restartOf }: { source: Source; restartOf?: string }) => source.type === "GIT"
      ? loadGit(id, source.repository, source.revision, restartOf)
      : loadFolder(id, source.folder, setProgress, restartOf),
    // The workspace may already be loading in another tab, even if this request fails.
    onSettled: () => client.invalidateQueries({ queryKey }),
  })

  if (loading.isPending) return <Busy>Checking loading status…</Busy>
  if (loading.error) return <Problem error={loading.error} retry={() => void loading.refetch()} />
  const stage = loading.data
  const saved = stage.result
  const restartOf = saved?.completedAt
  // A new completion in another tab supersedes a draft or error for the old result.
  const currentView = view?.restartOf === restartOf ? view : undefined
  const attempt = start.variables?.restartOf === restartOf ? start.variables : undefined
  const status = stage.status === "RUNNING" || start.isPending ? "RUNNING"
    : currentView?.mode === "edit" ? "PENDING"
    : currentView?.mode === "saved" ? "COMPLETED"
    : start.isError && attempt ? "FAILED"
    : stage.status
  const state = states[status]
  // A local failure can leave the previous attempt's error on the server.
  const conflict = start.error instanceof RequestError && start.error.status === 409
  const unchanged = stage.error === start.context?.error && stage.details === start.context?.details
  const requestFailed = start.isError && (!stage.error || (!conflict && unchanged))

  function edit(initial?: Source) {
    start.reset()
    setView({ mode: "edit", initial, restartOf })
  }

  function restart() {
    const source = saved?.source
    edit(source?.type === "GIT" && source.repository
      ? { type: "GIT", repository: source.repository, revision: source.revision ?? "" }
      : undefined)
  }

  function cancel() {
    start.reset()
    setView(saved ? { mode: "saved", restartOf: saved.completedAt } : undefined)
  }

  function submit(source: Source) {
    setProgress(undefined)
    setView(undefined)
    start.mutate({ source, restartOf })
  }

  return (
    <>
      <div className="mb-6 flex flex-wrap items-center gap-x-2.5 gap-y-2 sm:gap-3">
        <h1>Loading</h1>
        <span role="status" className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-medium ${state.className}`}>
          <span className="size-1.5 rounded-full bg-current" />{state.label}
        </span>
        {status === "COMPLETED" && (
          <Button variant="outline" aria-label="Restart stage" onClick={restart}
            className="ml-auto h-[38px] gap-1.5 border-primary/30 px-3 text-[13px] text-primary hover:bg-accent/60 sm:gap-2 sm:px-3.5 sm:text-sm">
            <RotateCcw /><span>Restart<span className="hidden sm:inline"> stage</span></span>
          </Button>
        )}
      </div>
      {status === "PENDING" && (
        <SourceForm initial={currentView?.mode === "edit" ? currentView.initial : undefined}
          submit={submit} cancel={saved ? cancel : undefined} />
      )}
      {status === "RUNNING" && <Running progress={stage.status === "RUNNING" ? stage : progress} />}
      {status === "FAILED" && (
        <section className="max-w-2xl space-y-4 rounded-xl border bg-white p-6 shadow-xs">
          <h2 className="flex items-center gap-2 font-semibold"><CircleAlert size={18} className="text-destructive" /> Project could not be loaded</h2>
          <p role="alert" className="text-sm wrap-anywhere">{requestFailed ? start.error.message : stage.error}</p>
          {!requestFailed && stage.details && (
            <details className="text-sm">
              <summary>Technical details</summary>
              <pre className="mt-2 max-h-52 overflow-auto rounded bg-muted p-3 text-xs wrap-anywhere whitespace-pre-wrap">{stage.details}</pre>
            </details>
          )}
          <div className="flex flex-wrap gap-2">
            <Button onClick={() => attempt ? submit(attempt.source) : edit()}><RotateCcw /> Retry</Button>
            <Button variant="outline" onClick={() => edit(attempt?.source)}>Change source</Button>
            {saved && <Button variant="ghost" onClick={cancel}>Back to project</Button>}
          </div>
        </section>
      )}
      {status === "COMPLETED" && saved && <ProjectView key={saved.completedAt} id={id} result={saved} />}
    </>
  )
}

function Running({ progress }: { progress?: Progress | LoadingStatus }) {
  const { operation, completed, total } = progress ?? {}
  const percent = total && completed != null ? Math.min(100, Math.round(100 * completed / total)) : undefined
  return (
    <section className="max-w-2xl space-y-5 rounded-xl border bg-white p-7 shadow-xs">
      <div className="flex justify-between gap-3 text-sm">
        <h2 aria-live="polite" className="font-medium wrap-anywhere">{operation ?? "Loading project"}</h2>
        <span className="shrink-0 text-muted-foreground tabular-nums">
          {percent !== undefined ? `${percent}%` : completed?.toLocaleString()}
        </span>
      </div>
      <div role="progressbar" aria-label={operation ?? "Loading project"} aria-valuenow={percent} className="h-1.5 overflow-hidden rounded-full bg-muted">
        {percent === undefined
          ? <div className="h-full w-1/3 rounded-full bg-primary motion-safe:animate-[scanning_1.4s_ease-in-out_infinite]" />
          : <div className="h-full bg-primary transition-all" style={{ width: `${percent}%` }} />}
      </div>
    </section>
  )
}
