import { describe, expect, it, vi } from "vitest";
import { renderHook } from "vitest-browser-react";

import { useMyDomainsQuery } from "@app/queries/xhandler/domains";

import { useDomainPermissions } from "./useDomainPermissions";

vi.mock(import("@app/queries/xhandler/domains"), () => ({
  useMyDomainsQuery: vi.fn(),
}));
vi.mock(import("./useSelectedDomain"), () => ({
  useSelectedDomain: () => "bodega",
}));

const mockDomains = (state: { isSuccess: boolean; permissions?: string[] }) =>
  vi.mocked(useMyDomainsQuery).mockReturnValue({
    isSuccess: state.isSuccess,
    data: state.isSuccess
      ? [
          { name: "otro", permissions: ["xhandler.emit_document"] },
          { name: "bodega", permissions: state.permissions ?? [] },
        ]
      : undefined,
  } as unknown as ReturnType<typeof useMyDomainsQuery>);

describe("useDomainPermissions", () => {
  it("allows what the URL's domain grants, not another domain", async () => {
    mockDomains({ isSuccess: true, permissions: ["xhandler.view_domain"] });
    const { result } = await renderHook(() => useDomainPermissions());
    expect(result.current.can("xhandler.view_domain")).toBe(true);
    expect(result.current.can("xhandler.emit_document")).toBe(false);
  });

  it("disables a denied action with the reason", async () => {
    mockDomains({ isSuccess: true, permissions: [] });
    const { result } = await renderHook(() => useDomainPermissions());
    expect(result.current.disabledProps("xhandler.emit_document")).toEqual({
      isAriaDisabled: true,
      tooltipProps: {
        content: "No tienes permiso para emitir comprobantes en este dominio.",
      },
    });
    expect(result.current.disabledProps("xhandler.view_domain")).toEqual({
      isAriaDisabled: true,
      tooltipProps: {
        content: "No tienes permiso para ver el dominio en este dominio.",
      },
    });
  });

  it("disables nothing until the domains load", async () => {
    mockDomains({ isSuccess: false });
    const { result } = await renderHook(() => useDomainPermissions());
    expect(result.current.can("xhandler.delete_domain")).toBe(true);
    expect(result.current.disabledProps("xhandler.delete_domain")).toEqual({});
  });
});
