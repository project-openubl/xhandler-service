import axios from "axios";

import type { ApiError } from "@app/client/xhandler";
import type { ISearchpeErrorData } from "@app/queries/utils/openapiErrorTypes";

/** A failure as the UI shows it (toast or form alert), ADR 0006. */
export interface IMutationErrorMessage {
  /** What failed, written by the UI: "No se pudo …". */
  title: string;
  /** The server's `detail` (or first validation message) as returned, or a generic reason. */
  description?: string;
  /** The server's other validation messages, shown under it. */
  detail?: string;
}

export const PERMISSION_DENIED_DESCRIPTION =
  "No tienes permiso para realizar esta acción.";

export const NETWORK_ERROR_DESCRIPTION =
  "No se pudo conectar con el servidor. Revisa tu conexión e inténtalo de nuevo.";

/** The generic reason for an HTTP error without a server message; never axios' English text. */
export const httpStatusDescription = (status: number): string =>
  `El servidor respondió con un error (HTTP ${status}).`;

const messagesOf = (value: unknown): string[] =>
  Array.isArray(value)
    ? value.filter((item): item is string => typeof item === "string")
    : typeof value === "string"
      ? [value]
      : [];

/**
 * An xhandler error body, as pulpcore's (Django REST framework's): `{detail}`, or for a 400 the
 * messages under each invalid field and the rest under `non_field_errors` (or a bare list).
 */
const isMessageList = (value: unknown): boolean =>
  Array.isArray(value) &&
  value.length > 0 &&
  value.every((item) => typeof item === "string");

const isXhandlerErrorData = (data: unknown): data is ApiError => {
  if (Array.isArray(data)) return isMessageList(data);
  if (typeof data !== "object" || data === null) return false;
  const values = Object.values(data);
  return (
    typeof (data as { detail?: unknown }).detail === "string" ||
    (values.length > 0 && values.every(isMessageList))
  );
};

/** The messages of each invalid field of an xhandler 400 (`{name: ["…"]}`), for forms. */
export const getApiFieldErrors = (error: unknown): Record<string, string[]> => {
  if (!axios.isAxiosError(error)) return {};
  const data: unknown = error.response?.data;
  if (!isXhandlerErrorData(data) || Array.isArray(data)) return {};
  return Object.fromEntries(
    Object.entries(data)
      .filter(([field]) => field !== "detail" && field !== "non_field_errors")
      .map(([field, value]) => [field, messagesOf(value)] as const)
      .filter(([, messages]) => messages.length > 0),
  );
};

/** The server's own words for an error body of either backend, if it has any. */
export const describeApiError = (
  data: unknown,
): { message?: string; detail?: string } => {
  if (isXhandlerErrorData(data)) {
    if (Array.isArray(data)) return { message: messagesOf(data).join(" ") };
    const record = data as Record<string, unknown>;
    if (typeof record.detail === "string") return { message: record.detail };
    const general = messagesOf(record.non_field_errors);
    const fields = Object.entries(record)
      .filter(([field]) => field !== "non_field_errors")
      .flatMap(([field, value]) =>
        messagesOf(value).map((message) => `${field}: ${message}`),
      );
    return general.length > 0
      ? {
          message: general[0],
          detail:
            [...general.slice(1), ...fields].join(" ").trim() || undefined,
        }
      : { message: fields.join(" ") };
  }
  if (typeof data === "string") {
    return data.trim() && !data.trimStart().startsWith("<")
      ? { message: data.trim() }
      : {};
  }
  const message = (data as ISearchpeErrorData | null)?.message;
  return typeof message === "string" && message ? { message } : {};
};

/**
 * Turns a failed request into what the UI shows: `fallback` names what failed ("No se pudo
 * cancelar el trabajo"), the server's messages follow as returned.
 */
export const getMutationErrorMessage = ({
  error,
  fallback,
}: {
  error: unknown;
  fallback: string;
}): IMutationErrorMessage => {
  if (!axios.isAxiosError(error)) {
    return error instanceof Error && error.message
      ? { title: fallback, description: error.message }
      : { title: fallback };
  }
  if (!error.response) {
    return { title: fallback, description: NETWORK_ERROR_DESCRIPTION };
  }
  const { message, detail } = describeApiError(error.response.data);
  if (error.response.status === 403) {
    return {
      title: fallback,
      description: message ?? PERMISSION_DENIED_DESCRIPTION,
      detail,
    };
  }
  return {
    title: fallback,
    description: message ?? httpStatusDescription(error.response.status),
    detail,
  };
};
