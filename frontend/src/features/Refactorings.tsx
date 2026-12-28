import { useEffect, useState, type FormEvent } from "react"
import { Link, useNavigate } from "react-router"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"
import { ArrowDown, Check, Ellipsis, FolderCode, Pencil, Plus, Search, Trash2 } from "lucide-react"
import {
  createRefactoring,
  deleteRefactoring,
  getRefactorings,
  renameRefactoring,
  type Refactoring,
} from "@/api/client"
import { Busy, Header, Problem } from "@/components/layout"
import { Button } from "@/components/ui/button"
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog"
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu"
import { Input } from "@/components/ui/input"

type Action = { kind: "Create" } | { kind: "Rename" | "Delete"; item: Refactoring }

function RefactoringDialog({ action, close }: { action: Action; close: () => void }) {
  const client = useQueryClient()
  const navigate = useNavigate()
  const [name, setName] = useState(action.kind === "Create" ? "" : action.item.name)
  const saving = useMutation({
    mutationFn: async () => {
      switch (action.kind) {
        case "Create": return createRefactoring(name.trim())
        case "Rename": return renameRefactoring(action.item.id, name.trim())
        case "Delete":
          await deleteRefactoring(action.item.id)
          client.removeQueries({ queryKey: ["refactoring", action.item.id] })
      }
    },
    onSuccess: (item) => {
      if (item) client.setQueryData(["refactoring", item.id], item)
      void client.invalidateQueries({ queryKey: ["refactorings"] })
      close()
      if (action.kind === "Create" && item) void navigate(`/refactorings/${item.id}`)
    },
  })
  const deleting = action.kind === "Delete"
  const disabled = saving.isPending || (!deleting && !name.trim())

  function submit(event: FormEvent) {
    event.preventDefault()
    if (!disabled) saving.mutate()
  }

  return (
    <Dialog open onOpenChange={(open) => { if (!open && !saving.isPending) close() }}>
      <DialogContent>
        <div>
          <DialogTitle className="text-xl font-semibold tracking-tight">
            {action.kind === "Create" ? "New refactoring" : `${action.kind} refactoring`}
          </DialogTitle>
          <DialogDescription className="mt-1.5 text-sm wrap-anywhere text-muted-foreground">
            {deleting
              ? `Delete “${name}” and its saved project and results? This cannot be undone.`
              : action.kind === "Rename"
                ? "Choose a new name for this refactoring."
                : "Name your refactoring. You'll choose the project next."}
          </DialogDescription>
        </div>
        <form onSubmit={submit} className="grid gap-5">
          {!deleting && (
            <label className="grid gap-2 text-sm font-medium">
              Name
              <Input value={name} onChange={(e) => setName(e.target.value)} required
                placeholder="University System" className="font-normal" disabled={saving.isPending} />
            </label>
          )}
          {saving.error && <Problem error={saving.error} />}
          <div className="flex justify-end gap-2">
            <Button type="button" variant="outline" disabled={saving.isPending} onClick={close}>Cancel</Button>
            <Button type="submit" variant={deleting ? "destructive" : "default"} disabled={disabled}>
              {action.kind === "Rename" ? "Save" : action.kind}
            </Button>
          </div>
        </form>
      </DialogContent>
    </Dialog>
  )
}

const dateFormat = new Intl.DateTimeFormat("en-GB", { dateStyle: "long" })
const timeFormat = new Intl.DateTimeFormat("en-GB", { timeStyle: "short" })
const preciseTimeFormat = new Intl.DateTimeFormat("en-GB", { timeStyle: "medium" })

function useLocalDates() {
  const [today, setToday] = useState(() => new Date())

  useEffect(() => {
    const midnight = new Date(today)
    midnight.setHours(24, 0, 0, 0)
    const timer = window.setTimeout(() => setToday(new Date()), midnight.getTime() - Date.now())
    return () => window.clearTimeout(timer)
  }, [today])

  const yesterday = new Date(today)
  yesterday.setDate(today.getDate() - 1)
  return { today: dateFormat.format(today), yesterday: dateFormat.format(yesterday) }
}

function LastUpdated({ item, today, yesterday }: { item: Refactoring; today: string; yesterday: string }) {
  const updated = new Date(item.updatedAt)
  const date = dateFormat.format(updated)
  const prefix = date === today ? "Today at" : date === yesterday ? "Yesterday at" : `${date},`

  return (
    <Link to={`/refactorings/${item.id}`} tabIndex={-1} className="relative">
      <time dateTime={item.updatedAt} title={`${date}, ${preciseTimeFormat.format(updated)}`}>
        {prefix} {timeFormat.format(updated)}
      </time>
    </Link>
  )
}

function RefactoringTable({ rows, open }: { rows: Refactoring[]; open: (action: Action) => void }) {
  const { today, yesterday } = useLocalDates()
  return (
    <div className="overflow-auto rounded-xl border bg-white shadow-xs">
      <table className="w-full text-left text-sm">
        <thead className="border-b bg-muted/60 text-xs text-muted-foreground">
          <tr className="[&>th]:px-5 [&>th]:py-3 [&>th]:font-medium">
            <th>Name</th>
            <th>Last completed stage</th>
            <th aria-sort="descending">Last updated <ArrowDown className="inline size-3.5" /></th>
            <th><span className="sr-only">Actions</span></th>
          </tr>
        </thead>
        <tbody className="divide-y">
          {rows.map(item => (
            <tr key={item.id} className="relative transition-colors hover:bg-muted/50 [&>td]:px-5 [&>td]:py-3.5">
              <td>
                <Link to={`/refactorings/${item.id}`} className="flex min-w-24 items-center gap-3 font-medium wrap-anywhere after:absolute after:inset-0">
                  <FolderCode className="hidden size-[18px] shrink-0 text-primary sm:block" />
                  {item.name}
                </Link>
              </td>
              <td>
                {item.lastCompletedStage
                  ? <span className="inline-flex items-center gap-1 rounded-full bg-accent px-2.5 py-1 text-xs font-medium text-primary"><Check size={13} />Loading</span>
                  : <span className="text-muted-foreground">—</span>}
              </td>
              <td className="text-muted-foreground">
                <LastUpdated item={item} today={today} yesterday={yesterday} />
              </td>
              <td className="w-12">
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <Button className="relative" variant="ghost" size="icon" aria-label={`Actions for ${item.name}`}>
                      <Ellipsis />
                    </Button>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="end">
                    <DropdownMenuItem onSelect={() => open({ kind: "Rename", item })}>
                      <Pencil /> Rename
                    </DropdownMenuItem>
                    <DropdownMenuItem onSelect={() => open({ kind: "Delete", item })} className="text-destructive focus:bg-rose-50">
                      <Trash2 /> Delete
                    </DropdownMenuItem>
                  </DropdownMenuContent>
                </DropdownMenu>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export function Refactorings() {
  const [action, setAction] = useState<Action>()
  const [filter, setFilter] = useState("")
  const list = useQuery({ queryKey: ["refactorings"], queryFn: getRefactorings })
  const rows = list.data?.filter(item => item.name.toLowerCase().includes(filter.trim().toLowerCase()))
    .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt)) ?? []
  const create = (
    <Button onClick={() => setAction({ kind: "Create" })}><Plus />New refactoring</Button>
  )

  return (
    <>
      <Header />
      <main className="mx-auto max-w-6xl px-5 py-10 sm:px-9 sm:py-14">
        <div className="mb-7 flex flex-wrap items-center justify-between gap-4">
          <h1>Refactorings</h1>
          {!!list.data?.length && create}
        </div>
        {list.isPending ? <Busy>Retrieving refactorings…</Busy>
          : list.error ? <Problem error={list.error} retry={() => void list.refetch()} />
          : !list.data.length ? (
            <div className="flex flex-col items-center rounded-2xl border bg-white px-6 py-20 text-center shadow-xs">
              <img src="/project.svg" alt="" width={180} height={120} />
              <h2 className="mt-5 text-xl font-semibold tracking-tight">No refactorings yet</h2>
              <p className="mt-2 mb-6 max-w-sm text-sm leading-6 text-balance text-muted-foreground">
                Create your first refactoring to load a local folder or a public Git repository.
              </p>
              {create}
            </div>
          ) : (
            <>
              <div className="relative mb-4 max-w-sm">
                <Search className="pointer-events-none absolute top-3 left-3 size-4 text-muted-foreground" />
                <Input type="search" aria-label="Search refactorings" placeholder="Search refactorings"
                  value={filter} onChange={(event) => setFilter(event.target.value)} className="pl-9" />
              </div>
              {rows.length ? <RefactoringTable rows={rows} open={setAction} /> : (
                <div className="rounded-xl border bg-white p-12 text-center text-sm text-muted-foreground">
                  No matching refactorings.
                  <Button variant="ghost" onClick={() => setFilter("")} className="ml-2 text-primary">Clear search</Button>
                </div>
              )}
            </>
          )}
        {action && <RefactoringDialog action={action} close={() => setAction(undefined)} />}
      </main>
    </>
  )
}
