// 这里原来放的是临时探针 DndProbe（+ 一个同名的旧宿主 DndConditionProvider），
// 2026-09-26 已删除，原因见 docs/上课自动免打扰.md 第 7 节：
//
// 它用 `condition://com.moning.kebiao/class-dnd`（和 ClassDnd 一模一样的 condition id）
// 建过一条名为「上课免打扰」、filter 为 INTERRUPTION_FILTER_NONE 的规则。
// 一旦这条规则留在系统里，ClassDnd 按 conditionId 找"第一条"时可能挑到它，
// 于是"开"打在这条上、"关"打在另一条上 —— 开生效、关打空，手机一直静音退不出来。
//
// 文件本身留个空壳是因为工作区的删除权限被策略挡住了（沙箱不允许删文件）。
// 里面已经没有任何类，不会参与编译。
package com.moning.kebiao.notify
