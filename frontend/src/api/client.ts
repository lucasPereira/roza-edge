import createClient from "openapi-fetch"
import type { components, paths } from "./generated/schema"

type Schemas = components["schemas"]
export type Refactoring = Schemas["Refactoring"]
export type LoadingStatus = Schemas["LoadingStatus"]
export type LoadingResult = NonNullable<Schemas["LoadingResult"]>

const api = createClient<paths>()
const refactorings = "/api/refactorings"
const refactoring = "/api/refactorings/{id}"

export class RequestError extends Error {
  constructor(message: string, readonly status: number) {
    super(message)
  }
}

export function requestError(error: unknown, status: number) {
  if (error && typeof error === "object" && "message" in error && typeof error.message === "string") {
    return new RequestError(error.message, status)
  }
  return new RequestError(`The request could not be completed (HTTP ${status}).`, status)
}

function read<T>({ response, data, error }: { response: Response; data?: T; error?: unknown }): T {
  if (!response.ok || data === undefined) throw requestError(error, response.status)
  return data
}

export const getRefactorings = () => api.GET(refactorings).then(read<Refactoring[]>)

export const getRefactoring = (id: string) =>
  api.GET(refactoring, { params: { path: { id } } }).then(read<Refactoring>)

export const createRefactoring = (name: string) =>
  api.POST(refactorings, { body: { name } }).then(read<Refactoring>)

export const renameRefactoring = (id: string, name: string) =>
  api.PATCH(refactoring, { params: { path: { id } }, body: { name } }).then(read<Refactoring>)

export async function deleteRefactoring(id: string) {
  const { response, error } = await api.DELETE(refactoring, { params: { path: { id } } })
  if (!response.ok) throw requestError(error, response.status)
}

export const getLoading = (id: string, signal: AbortSignal) =>
  api.GET("/api/refactorings/{id}/loading", { params: { path: { id } }, signal }).then(read<LoadingStatus>)

export async function loadGit(id: string, repository: string, revision: string, restartOf?: string) {
  const { response, error } = await api.POST("/api/refactorings/{id}/loading/git", {
    params: { path: { id }, query: { restartOf } },
    body: { repository, revision: revision || undefined },
  })
  if (!response.ok) throw requestError(error, response.status)
}

export async function getFile(id: string, path: string, completedAt: string, signal: AbortSignal) {
  const { response, data, error } = await api.GET("/api/refactorings/{id}/files", {
    params: { path: { id }, query: { path, completedAt } },
    parseAs: "text",
    signal,
  })
  if (!response.ok) throw requestError(error, response.status)
  return data ?? ""
}
