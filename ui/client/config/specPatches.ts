/**
 * In-place patches applied to the committed OpenAPI specs before generation (hey-api's
 * `parser.patch.input`). The committed files stay byte-identical to the Maven builds; every
 * deviation is listed here with its reason (docs/ui/internals/api-clients.md).
 */

interface ISpec {
  paths?: Record<string, unknown>;
  servers?: unknown;
}

/**
 * Keeps the paths under the backend's API prefix (`/xhandler/`, `/api/`) whose remainder passes
 * `keep`, without the prefix: the generated client's `baseURL` is the UI's proxy prefix
 * (`/api/xhandler`), which the proxies rewrite back to the backend's.
 */
const rebasePaths = ({
  spec,
  prefix = "/api",
  keep,
}: {
  spec: ISpec;
  prefix?: string;
  keep: (path: string) => boolean;
}): void => {
  spec.paths = Object.fromEntries(
    Object.entries(spec.paths ?? {}).flatMap(([path, item]) => {
      if (!path.startsWith(`${prefix}/`)) return [];
      const rebased = path.slice(prefix.length);
      return keep(rebased) ? [[rebased, item]] : [];
    }),
  );
  // The servers SmallRye writes are the build host's; requests go through the proxy.
  delete spec.servers;
};

/**
 * xhandler-service: everything under its API root (`/xhandler`, pulpcore's API_ROOT): the
 * domain endpoints (`/{domain}/api/v1/*`) and the ones without a domain (`/api/v1/status`,
 * `/api/v1/public/*`).
 */
export const patchXhandlerSpec = (spec: ISpec): void => {
  rebasePaths({
    spec,
    prefix: "/xhandler",
    keep: (path) => !path.startsWith("/api/admin/"),
  });
};

/** xhandler-service's admin document: keep `/xhandler/api/admin/v1/*` (platform console, ADR 0012). */
export const patchXhandlerAdminSpec = (spec: ISpec): void => {
  rebasePaths({
    spec,
    prefix: "/xhandler",
    keep: (path) => path.startsWith("/api/admin/v1/"),
  });
};

/** Endpoints of searchpe the UI never calls: basic-auth user management. */
const SEARCHPE_DROPPED_PATHS = [/^\/admin\//, /^\/current-user\//];

/** searchpe: keep its REST API (camelCase JSON-B, documented as served) minus the dropped endpoints. */
export const patchSearchpeSpec = (spec: ISpec): void => {
  rebasePaths({
    spec,
    keep: (path) =>
      !SEARCHPE_DROPPED_PATHS.some((pattern) => pattern.test(path)),
  });
};
