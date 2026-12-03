import type { Project } from './types';

export const UNGROUPED_PROJECT_ID = '__ungrouped__';

/** 扁平化项目树（含子项），用于槽位映射与查找 */
export function flattenProjects(list: Project[]): Project[] {
  const result: Project[] = [];
  for (const p of list) {
    result.push(p);
    if (p.children?.length) {
      result.push(...flattenProjects(p.children));
    }
  }
  return result;
}

/** 同步叶子项目设备计数；父级汇总子项 */
export function syncProjectCounts(projects: Project[]) {
  const update = (list: Project[]) => {
    list.forEach((project) => {
      if (project.children?.length) {
        update(project.children);
        project.slotCount = project.children.reduce(
          (sum, c) => sum + c.slotCount,
          0,
        );
      } else {
        let count = 0;
        Object.values(project.slotMap).forEach((slots) => {
          count += slots.length;
        });
        project.slotCount = count;
      }
    });
  };
  update(projects);
}
