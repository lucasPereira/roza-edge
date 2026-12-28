import type { ReactNode } from "react"
import { Link } from "react-router"
import { CircleAlert, LoaderCircle } from "lucide-react"
import { Button } from "./ui/button"

export function Header({ children }: { children?: ReactNode }) {
  return (
    <header className="border-b bg-white">
      <div className="mx-auto flex h-16 max-w-[1600px] items-center gap-5 px-5 sm:px-9">
        <Link to="/" className="flex shrink-0 items-center gap-2.5 rounded-md text-[19px] font-semibold tracking-[-.045em]">
          <img src="/rose.svg" width={30} height={30} alt="" />
          Róża Edge
        </Link>
        {children}
      </div>
    </header>
  )
}

export function Busy({ children }: { children: ReactNode }) {
  return (
    <div role="status" className="flex items-center justify-center gap-2 py-16 text-sm text-muted-foreground">
      <LoaderCircle className="size-4 motion-safe:animate-spin" /> {children}
    </div>
  )
}

export function Problem({ error, retry }: { error: Error; retry?: () => void }) {
  return (
    <div role="alert" className="flex flex-wrap items-center gap-2 rounded-lg bg-rose-50 p-3 text-sm text-destructive">
      <CircleAlert className="size-4 shrink-0" />
      <span className="min-w-0 flex-1 wrap-anywhere">{error.message}</span>
      {retry && <Button variant="outline" onClick={retry}>Retry</Button>}
    </div>
  )
}
