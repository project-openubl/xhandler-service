import { readFileSync } from "node:fs";

import { type APIResponse, expect, type Page } from "@playwright/test";

import { randomRuc } from "../pom/domainAdminPages";
import { E2E_USERNAME } from "./auth";

/** Where `auth.setup.ts` leaves what it prepared (ids, the domain's name), for the specs to read. */
/** Where e2e domains keep their files (pulp's FileSystem backend), on the stack's machine. */
export const E2E_DOMAIN_LOCATION =
  process.env.E2E_DOMAIN_LOCATION ?? "/tmp/xhandler-e2e-domains";

export const FIXTURES_PATH = ".auth/fixtures.json";

/** What `auth.setup.ts` prepared through the API (see `ensureFixtures`). */
export interface IE2eFixtures {
  /** The domain's name, the one in the UI's and the API's paths. */
  domain: string;
  /** A company on the SUNAT fake that issued a document to itself and received it. */
  companyId: string;
  /** The issued document's buyer link token (`access_url`), for the public portal. */
  publicDocumentToken?: string;
}

/** The fixtures `auth.setup.ts` wrote; undefined when it hasn't run (only the public project). */
export const readFixtures = (): IE2eFixtures | undefined => {
  try {
    return JSON.parse(readFileSync(FIXTURES_PATH, "utf8")) as IE2eFixtures;
  } catch {
    return undefined;
  }
};

/** The logged-in user's access token, from the app's OIDC session (sessionStorage). */
const accessToken = async (page: Page): Promise<string> => {
  const token = await page.evaluate(() => {
    for (const key of Object.keys(sessionStorage)) {
      if (key.startsWith("oidc.user:")) {
        const user = JSON.parse(sessionStorage.getItem(key) ?? "{}") as {
          access_token?: string;
        };
        return user.access_token;
      }
    }
    return undefined;
  });
  expect(token, "the login left no OIDC session").toBeTruthy();
  return token!;
};

const ok = async (response: APIResponse, what: string) => {
  if (!response.ok()) {
    throw new Error(
      `${what} failed: ${response.status()} ${await response.text()}`,
    );
  }
  return response;
};

/** A unique domain name (`^[-a-zA-Z0-9_]+$`, up to 50 characters). */
export const randomDomainName = (): string =>
  `e2e-${crypto.randomUUID().slice(0, 8)}`;

/** Statuses a sign-up may answer when the user can't (or needn't) create another domain. */
const SIGN_UP_REFUSALS = new Set([400, 403, 409, 422, 429]);

/**
 * Prepares, through the xhandler API, what the domain specs need on a stack that may be
 * fresh or may have outlived earlier runs, so they run instead of skipping:
 *
 * - a domain with a random name: signs the e2e user up (`POST /domains`) when they belong to
 *   none;
 * - a company (a random RUC; every company starts on the SUNAT fake) when it has none;
 * - a factura the company issues to itself (the fake accepts it), whose buyer link is the
 *   public portal's, and whose XML the company then receives as a reception;
 * - a webhook, when the domain has none.
 *
 * Writes the domain's name and the ids to `FIXTURES_PATH`.
 */
export const ensureFixtures = async (page: Page): Promise<IE2eFixtures> => {
  const token = await accessToken(page);
  const headers = { Authorization: `Bearer ${token}` };
  const api = "/api/xhandler";
  const get = async <T>(path: string): Promise<T> =>
    (await (
      await ok(
        await page.request.get(`${api}${path}`, { headers }),
        `GET ${path}`,
      )
    ).json()) as T;
  const post = async <T>(
    path: string,
    data: unknown,
    extraHeaders: Record<string, string> = {},
  ): Promise<T> =>
    (await (
      await ok(
        await page.request.post(`${api}${path}`, {
          headers: { ...headers, ...extraHeaders },
          data,
        }),
        `POST ${path}`,
      )
    ).json()) as T;

  // The domain: a random name, since names are unique and the stack outlives the run. The
  // oldest one is reused, so every run lands on the same domain.
  // The default domain is every installation's (the superuser sees it too): not the e2e domain
  const myDomains = async () =>
    (
      await get<{ results: { name: string }[] }>(
        `/default/api/v1/domains?ordering=xh_created&limit=1&q=${encodeURIComponent("NOT name=default")}`,
      )
    ).results;
  if ((await myDomains()).length === 0) {
    const created = await page.request.post(`${api}/default/api/v1/domains`, {
      headers,
      data: {
        name: randomDomainName(),
        description: `E2E ${E2E_USERNAME}`,
        // pulp's storage_class is required: a directory the stack's backend can write
        storage_class: "xhandler.storage.FileSystem",
        storage_settings: { location: E2E_DOMAIN_LOCATION },
      },
    });
    if (!created.ok() && !SIGN_UP_REFUSALS.has(created.status())) {
      await ok(created, "Creating the e2e domain");
    }
  }
  const domains = await myDomains();
  expect(
    domains.length,
    "the e2e user still belongs to no domain",
  ).toBeGreaterThan(0);
  const domain = domains[0].name;

  // The company
  // Paged (PageCompanyView): the first page is enough to reuse one
  const { results: companies } = await get<{
    results: { id: string; ruc: string }[];
  }>(`/${domain}/api/v1/companies`);
  const company =
    companies[0] ??
    (await (async () => {
      const ruc = randomRuc();
      return post<{ id: string; ruc: string }>(`/${domain}/api/v1/companies`, {
        ruc,
        razon_social: `E2E ${ruc} SAC`,
      });
    })());

  // A factura to itself: a document for the lists, a buyer link, and a reception
  const issued = await post<{ id: string; access_url?: string }>(
    `/${domain}/api/v1/companies/${company.id}/documents`,
    {
      serie: "F001",
      document: {
        kind: "Invoice",
        spec: {
          cliente: {
            tipo_documento_identidad: "6",
            numero_documento_identidad: company.ruc,
            nombre: "Cliente E2E SAC",
          },
          detalles: [{ descripcion: "Servicio E2E", cantidad: 1, precio: 100 }],
        },
      },
    },
    { "Idempotency-Key": crypto.randomUUID() },
  );
  const xml = await ok(
    await page.request.get(
      `${api}/${domain}/api/v1/documents/${issued.id}/files/xml`,
      { headers },
    ),
    "GET the issued XML",
  );
  await ok(
    await page.request.post(
      `${api}/${domain}/api/v1/companies/${company.id}/receptions`,
      {
        headers,
        multipart: {
          xml: {
            name: "factura.xml",
            mimeType: "application/xml",
            buffer: await xml.body(),
          },
        },
      },
    ),
    "POST a reception",
  );

  // A webhook (deliveries to it may fail: the specs only read the list)
  const webhooks = await get<unknown[]>(`/${domain}/api/v1/webhooks`);
  if (webhooks.length === 0) {
    const created = await page.request.post(
      `${api}/${domain}/api/v1/webhooks`,
      {
        headers,
        data: {
          url: "https://example.com/xhandler-e2e",
          events: ["document.accepted"],
        },
      },
    );
    await ok(created, "POST a webhook");
  }

  return {
    domain,
    companyId: company.id,
    publicDocumentToken: issued.access_url?.split("/").pop(),
  };
};
