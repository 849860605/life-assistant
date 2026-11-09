-- 对话状态：当前在做什么事、已知条件（地点、日期、天数……），每轮路由时更新，技能按它理解"这句话没说的条件"
ALTER TABLE t_conversation ADD COLUMN state TEXT;
-- 长对话压缩：summary 是更早对话的摘要，summary_until 是摘要已经覆盖到的最后一条消息 id
ALTER TABLE t_conversation ADD COLUMN summary_until BIGINT;
