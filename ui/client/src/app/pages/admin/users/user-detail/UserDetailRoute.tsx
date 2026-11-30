import type React from "react";

import { getRouteApi } from "@tanstack/react-router";

import { UserDetail } from "./UserDetail";

const routeApi = getRouteApi("/_authenticated/administracion/usuarios/$userId");

export const UserDetailRoute: React.FC = () => {
  const { userId } = routeApi.useLoaderData();
  return <UserDetail userId={userId} />;
};
