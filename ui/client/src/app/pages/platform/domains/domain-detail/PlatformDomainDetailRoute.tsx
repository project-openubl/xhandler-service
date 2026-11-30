import type React from "react";

import { getRouteApi } from "@tanstack/react-router";

import { PlatformDomainDetail } from "./PlatformDomainDetail";

const routeApi = getRouteApi("/_authenticated/plataforma/dominios/$domain");

export const PlatformDomainDetailRoute: React.FC = () => {
  const { domain } = routeApi.useLoaderData();
  return <PlatformDomainDetail domain={domain} />;
};
