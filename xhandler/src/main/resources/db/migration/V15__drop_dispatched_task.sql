-- Unused since tasks are visible through pulp's task_user_dispatcher role (V10): a SECURITY DEFINER
-- function nothing calls is only attack surface.
DROP FUNCTION IF EXISTS xhandler.dispatched_task(uuid, uuid);
