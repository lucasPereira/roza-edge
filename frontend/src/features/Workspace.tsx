import { Link, useParams } from "react-router"
import { useQuery } from "@tanstack/react-query"
import { ArrowUpRight, Braces, ChevronRight, FileOutput, FolderInput, Layers, LockKeyhole, Network, Ruler, WandSparkles } from "lucide-react"
import { getRefactoring } from "@/api/client"
import { Busy, Header, Problem } from "@/components/layout"
import { Loading } from "./Loading"

const stages = [
  { name: "Loading", Icon: FolderInput },
  { name: "Parsing", Icon: Braces },
  { name: "Decomposition", Icon: Layers },
  { name: "Measurement", Icon: Ruler },
  { name: "Clustering", Icon: Network },
  { name: "Refactoring", Icon: WandSparkles },
  { name: "Writing", Icon: FileOutput },
]

function Pipeline() {
  return (
    <aside aria-label="Pipeline" className="flex shrink-0 gap-2 overflow-x-auto border-b bg-white p-3 md:w-56 md:flex-col md:overflow-visible md:border-r md:border-b-0 md:px-4 md:pt-9 md:pb-4.5 lg:w-64 lg:px-6">
      <h2 className="mb-2 hidden px-3 text-xs font-semibold tracking-wider text-muted-foreground uppercase md:block">Pipeline</h2>
      <ol className="flex shrink-0 gap-1 md:flex-col">
        {stages.map(({ name, Icon }, i) => (
          <li key={name} aria-current={i === 0 ? "step" : undefined} aria-disabled={i > 0}
            title={i ? "Not yet available" : undefined}
            className="flex items-center gap-2.5 rounded-lg px-3 py-2.5 text-sm font-medium text-muted-foreground aria-[current=step]:bg-accent aria-[current=step]:text-primary md:gap-3">
            <Icon size={17} />{name}
            {i > 0 && <LockKeyhole className="ml-auto size-3.5 text-stone-400" aria-hidden />}
          </li>
        ))}
      </ol>
      <div className="shrink-0 border-l pl-1.5 md:mt-auto md:border-t md:border-l-0 md:pt-3.5 md:pl-0">
        <a
          href="https://github.com/lucasPereira/roza-edge"
          target="_blank"
          rel="noopener noreferrer"
          aria-label="View Róża Edge on GitHub (opens in a new tab)"
          className="flex h-10 items-center gap-2.5 rounded-lg px-3 text-sm font-medium text-foreground/80 hover:bg-accent hover:text-foreground"
        >
          <img src="/github.svg" width={20} height={20} alt="" />
          GitHub
          <ArrowUpRight size={16} className="ml-auto text-muted-foreground" aria-hidden />
        </a>
      </div>
    </aside>
  )
}

export function Workspace() {
  const { id = "" } = useParams()
  const project = useQuery({ queryKey: ["refactoring", id], queryFn: () => getRefactoring(id) })
  return (
    <>
      <Header>
        <nav aria-label="Breadcrumb" className="flex min-w-0 items-center gap-2.5 border-l pl-5 text-sm">
          <Link to="/" className="text-muted-foreground hover:text-primary">Refactorings</Link>
          <ChevronRight size={14} className="hidden shrink-0 text-muted-foreground sm:block" />
          <span className="hidden truncate font-medium sm:inline" aria-current="page">{project.data?.name}</span>
        </nav>
      </Header>
      <div className="mx-auto flex max-w-[1600px] flex-col md:min-h-[calc(100dvh-4.0625rem)] md:flex-row">
        <Pipeline />
        <main className="min-w-0 flex-1 px-5 py-8 md:px-8 lg:px-12">
          {project.isPending ? <Busy>Opening refactoring…</Busy>
            : project.error ? <Problem error={project.error} retry={() => void project.refetch()} />
            : (
              <>
                <h2 className="mb-1 truncate text-sm text-muted-foreground sm:hidden">{project.data.name}</h2>
                <Loading id={id} key={id} />
              </>
            )}
        </main>
      </div>
    </>
  )
}
