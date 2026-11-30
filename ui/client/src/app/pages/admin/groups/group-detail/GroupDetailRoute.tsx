import type React from "react";

import { getRouteApi } from "@tanstack/react-router";

import { GroupDetail } from "./GroupDetail";

const routeApi = getRouteApi("/_authenticated/administracion/grupos/$groupId");

export const GroupDetailRoute: React.FC = () => {
  const { groupId } = routeApi.useLoaderData();
  return <GroupDetail groupId={groupId} />;
};
