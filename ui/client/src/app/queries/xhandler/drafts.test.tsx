import type React from "react";

import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { describe, expect, it, vi } from "vitest";
import { renderHook } from "vitest-browser-react";

import { issueDraft, updateDraft } from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import {
  draftKeys,
  isDraftConflict,
  useDraftIssueMutation,
  useDraftUpdateMutation,
} from "./drafts";

vi.mock(import("@app/client/xhandler"), () => ({
  createDraft: vi.fn(),
  deleteDraft: vi.fn(),
  getDraft: vi.fn(),
  issueDraft: vi.fn(),
  listDrafts: vi.fn(),
  updateDraft: vi.fn(),
}));
vi.mock(import("@app/hooks/useSelectedDomain"), () => ({
  useSelectedDomain: vi.fn(),
}));
vi.mock(import("./documents"), () => ({
  documentKeys: {
    list: (domain: string) => ["documents", domain, "list"],
  } as never,
}));

const INPUT = { kind: "Invoice", spec: {}, version: 4 };

const conflict = (status = 409) => ({
  isAxiosError: true,
  response: { status, data: { detail: "Conflicto" } },
});

const setUp = () => {
  vi.mocked(useSelectedDomain).mockReturnValue("t1");
  const queryClient = new QueryClient({
    defaultOptions: { mutations: { retry: false } },
  });
  const invalidate = vi.spyOn(queryClient, "invalidateQueries");
  const wrapper = ({ children }: { children: React.ReactNode }) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  );
  return { invalidate, wrapper };
};

const invalidatedKeys = (invalidate: {
  mock: { calls: unknown[][] };
}): unknown[] =>
  invalidate.mock.calls.map(
    ([filters]) => (filters as { queryKey: unknown }).queryKey,
  );

describe("isDraftConflict", () => {
  it("is a draft write refused with 409", () => {
    expect(isDraftConflict(conflict())).toBe(true);
    expect(isDraftConflict(conflict(400))).toBe(false);
    expect(isDraftConflict(new Error("x"))).toBe(false);
  });
});

describe("draft writes after a 409", () => {
  it("refetch the draft and the lists when a save conflicts", async () => {
    const { invalidate, wrapper } = setUp();
    vi.mocked(updateDraft).mockRejectedValue(conflict());
    const onError = vi.fn();
    const { result } = await renderHook(
      () => useDraftUpdateMutation("d1", { onError }),
      { wrapper },
    );

    await expect(result.current.mutateAsync(INPUT)).rejects.toEqual(conflict());

    expect(invalidatedKeys(invalidate)).toEqual(
      expect.arrayContaining([
        draftKeys.detail("t1", "d1"),
        draftKeys.list("t1"),
      ]),
    );
    expect(onError).toHaveBeenCalledOnce();
  });

  it("refetch the draft and the lists when an issue conflicts", async () => {
    const { invalidate, wrapper } = setUp();
    vi.mocked(issueDraft).mockRejectedValue(conflict());
    const { result } = await renderHook(() => useDraftIssueMutation(), {
      wrapper,
    });

    await expect(
      result.current.mutateAsync({
        draftId: "d1",
        version: 4,
        idempotencyKey: "k",
      }),
    ).rejects.toEqual(conflict());

    expect(invalidatedKeys(invalidate)).toEqual(
      expect.arrayContaining([
        draftKeys.detail("t1", "d1"),
        draftKeys.list("t1"),
      ]),
    );
  });

  it("leave the cache alone on any other failure", async () => {
    const { invalidate, wrapper } = setUp();
    vi.mocked(updateDraft).mockRejectedValue(conflict(400));
    const { result } = await renderHook(() => useDraftUpdateMutation("d1"), {
      wrapper,
    });

    await expect(result.current.mutateAsync(INPUT)).rejects.toEqual(
      conflict(400),
    );

    expect(invalidate).not.toHaveBeenCalled();
  });
});
