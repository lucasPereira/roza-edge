import { afterEach, expect, test, vi } from "vitest"
import { folderData, loadFolder } from "./upload"

afterEach(() => vi.unstubAllGlobals())

function file(name: string, contents = "") {
  const handle: Pick<FileSystemFileHandle, "kind" | "name" | "getFile"> = {
    kind: "file", name, getFile: vi.fn(async () => new File([contents], name)),
  }
  return handle as FileSystemFileHandle
}

function folder(name: string, ...entries: (FileSystemFileHandle | FileSystemDirectoryHandle)[]) {
  const handle: Pick<FileSystemDirectoryHandle, "kind" | "name" | "values"> = {
    kind: "directory", name, values: vi.fn(async function* () {
      yield* entries
      return undefined
    }),
  }
  return handle as FileSystemDirectoryHandle
}

test("matches the loader's directory-relative rules, negations and sibling boundaries", async () => {
  const ignored = folder("ignored", file(".gitignore", "!keep.log"), file("keep.log"))
  const skippedFile = file("skip.log")
  const root = folder("project",
    file("root.txt"),
    folder("module", file("root.txt"), file("out"), folder("nested", file("out"), file("skip.tmp")),
      file("keep.log"), skippedFile, file(".gitignore", "/out\n!*.log\nskip.log\n")),
    folder("other", file("out"), file("keep.log")),
    ignored,
    file(".gitignore", "/root.txt\n*.log\n**/nested/*.tmp\nignored/\n!ignored/keep.log\n"),
  )

  const counts: number[] = []
  const body = await folderData(root, count => counts.push(count))
  expect(body.get("directoryName")).toBe("project")
  expect(body.get("paths")).toBe(JSON.stringify([
    "module/root.txt", "module/nested/out", "module/keep.log", "module/.gitignore", "other/out", ".gitignore",
  ]))
  expect(counts).toEqual([1, 2, 3, 4, 5, 6])
  expect(ignored.values).not.toHaveBeenCalled()
  expect(skippedFile.getFile).not.toHaveBeenCalled()
})

test("preserves case and sends consulted rules once without counting ignored rules as project files", async () => {
  const rules = file(".gitignore", "!expected.log\n")
  const contents = "\uFEFF*.log\r\nmodule/.gitignore\r\n"
  const root = folder("project", file(".gitignore", contents),
    folder("module", file("expected.log", "expected"), file("actual.log"), rules, file("case.LOG", "upper")))
  const counts: number[] = []
  const body = await folderData(root, count => counts.push(count))
  expect(body.get("paths")).toBe(JSON.stringify([
    ".gitignore", "module/expected.log", "module/.gitignore", "module/case.LOG",
  ]))
  const files = body.getAll("files")
  expect(files.map(part => typeof part === "string" ? part : part.name)).toEqual(["0", "1", "2", "3"])
  expect(await Promise.all(files.map(part => typeof part === "string" ? part : part.text())))
    .toEqual(["*.log\r\nmodule/.gitignore\r\n", "expected", "!expected.log\n", "upper"])
  expect(rules.getFile).toHaveBeenCalledOnce()
  expect(counts).toEqual([1, 2, 3])
})

test("matches CR-only lines without modifying the uploaded rules", async () => {
  const contents = ".env\r*.key\r"
  const root = folder("project", file(".gitignore", contents), file(".env"), file("server.key"), file("public"))
  const body = await folderData(root, vi.fn())
  expect(body.get("paths")).toBe(JSON.stringify([".gitignore", "public"]))
  const rules = body.get("files")
  expect(rules instanceof File && await rules.text()).toBe(contents)
})

test("a restored directory inherits remaining rules and keeps its exceptions local", async () => {
  const root = folder("project",
    file(".gitignore", "out/\n*.tmp\n"),
    folder("module", file(".gitignore", "!out/\n"), folder("out", file("keep"), file("skip.tmp"))),
    folder("other", folder("out", file("skip"))))
  const body = await folderData(root, vi.fn())
  expect(body.get("paths")).toBe(JSON.stringify([".gitignore", "module/.gitignore", "module/out/keep"]))
})

test("a newline in a restored directory name cannot introduce another ignore rule", async () => {
  const root = folder("project", file(".gitignore", "out*/\n"),
    folder("module", file(".gitignore", "!out*/\n"), folder("out\nname", file("keep"))))
  const body = await folderData(root, vi.fn())
  expect(body.get("paths")).toBe(JSON.stringify([".gitignore", "module/.gitignore", "module/out\nname/keep"]))
})

test("skips Git metadata at every depth and accepts folders without ignore files", async () => {
  const metadata = folder(".git", file("HEAD"))
  const pointer = file(".git")
  const root = folder("project", metadata, folder("module", pointer, file(".hidden")), file(".gitmodules"))
  const body = await folderData(root, vi.fn())
  expect(body.get("paths")).toBe(JSON.stringify(["module/.hidden", ".gitmodules"]))
  await expect(folderData(metadata, vi.fn())).rejects.toThrow("Select the project folder")
  expect(metadata.values).not.toHaveBeenCalled()
  expect(pointer.getFile).not.toHaveBeenCalled()
})

test("an error reading the rule contents prevents uploading even previously collected files", async () => {
  const rules = file(".gitignore")
  const broken = new File([], ".gitignore")
  vi.spyOn(broken, "text").mockRejectedValue(new Error("Unreadable"))
  vi.mocked(rules.getFile).mockResolvedValue(broken)
  const root = folder("project", file("first"), folder("backend", rules))
  const request = vi.fn()
  vi.stubGlobal("XMLHttpRequest", request)
  await expect(loadFolder("id", root, vi.fn())).rejects.toThrow(
    "Unable to read backend/.gitignore. Check the file permissions and try again.",
  )
  expect(request).not.toHaveBeenCalled()
})
