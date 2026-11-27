import { create } from "zustand";
import { createJSONStorage, persist } from "zustand/middleware";

interface ILastDomainState {
  /** The name of the domain the user last opened, so the sidebar can link to its pages. */
  lastDomain: string | null;
  setLastDomain: (domain: string) => void;
  reset: () => void;
}

/** Outlives every page: the sidebar reads it outside domain pages (ADR 0002). */
export const useLastDomainStore = create<ILastDomainState>()(
  persist(
    (set) => ({
      lastDomain: null,
      setLastDomain: (domain) => set({ lastDomain: domain }),
      reset: () => set({ lastDomain: null }),
    }),
    {
      name: "openubl-ui/last-domain",
      version: 1,
      storage: createJSONStorage(() => localStorage),
      partialize: (state) => ({ lastDomain: state.lastDomain }),
    },
  ),
);

/** Other tabs write the same key; re-read it so a tab doesn't overwrite theirs. */
export const syncLastDomainAcrossTabs = () => {
  window.addEventListener("storage", (event) => {
    if (event.key === "openubl-ui/last-domain") {
      void useLastDomainStore.persist.rehydrate();
    }
  });
};
