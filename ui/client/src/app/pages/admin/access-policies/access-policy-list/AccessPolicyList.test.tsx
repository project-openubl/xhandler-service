import type { ReactNode } from "react";

import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import { useNotifications } from "@app/hooks/useNotifications";
import {
  useAccessPoliciesListQuery,
  useAccessPolicyResetMutation,
  useAccessPolicyUpdateMutation,
} from "@app/queries/xhandler/accessPolicies";

import { AccessPolicyList } from "./AccessPolicyList";

vi.mock(import("@app/components/IamGate"), () => ({
  IamGate: ({ children }: { children: ReactNode }) => children,
}));
vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/hooks/usePersistentState"), async () => {
  const { useState } = await import("react");
  return {
    definePersistentState: ((definition: unknown) => definition) as never,
    usePersistentState: (({ defaultValue }: { defaultValue: unknown }) =>
      useState(defaultValue)) as never,
  };
});
vi.mock(import("@app/queries/xhandler/accessPolicies"), () => ({
  useAccessPoliciesListQuery: vi.fn(),
  useAccessPolicyResetMutation: vi.fn(),
  useAccessPolicyUpdateMutation: vi.fn(),
}));

const policy = (viewset: string, customized: boolean) => ({
  xh_href: `/xhandler/default/api/v1/access_policies/${viewset}/`,
  prn: `prn:xhandler.accesspolicy:${viewset}`,
  xh_created: "2026-12-01T00:00:00Z",
  viewset_name: viewset,
  statements: [{ action: ["*"], principal: ["admin"], effect: "allow" }],
  creation_hooks: [],
  customized,
});

describe("AccessPolicyList", () => {
  it("lists the policies and resets only a customized one", async () => {
    vi.mocked(useNotifications).mockReturnValue({
      addNotification: vi.fn(),
    } as unknown as ReturnType<typeof useNotifications>);
    vi.mocked(useAccessPoliciesListQuery).mockReturnValue({
      data: {
        count: 2,
        results: [policy("domains", false), policy("tasks", true)],
      },
      isLoading: false,
      error: null,
    } as unknown as ReturnType<typeof useAccessPoliciesListQuery>);
    vi.mocked(useAccessPolicyResetMutation).mockReturnValue({
      mutate: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useAccessPolicyResetMutation>);
    vi.mocked(useAccessPolicyUpdateMutation).mockReturnValue({
      mutate: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useAccessPolicyUpdateMutation>);

    const screen = await render(<AccessPolicyList />);

    await expect.element(screen.getByText("Personalizada")).toBeVisible();
    await expect
      .element(screen.getByText("Por defecto", { exact: true }))
      .toBeVisible();
    await screen
      .getByRole("button", { name: /acciones|kebab/i })
      .first()
      .click();
    await expect
      .element(screen.getByRole("menuitem", { name: "Restablecer" }))
      .toHaveAttribute("aria-disabled", "true");
  });
});
