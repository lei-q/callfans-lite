/** 前端登录页路径（勿用 /auth/login，会与 auth 接口代理冲突） */
export const APP_LOGIN_PATH = '/login';

/** 项目遥控器页面路径：白名单页面，无需登录/token 即可访问 */
export const REMOTE_CONTROL_PATH = '/remote-control';

/** VMAOS WebRTC 投屏验证页：白名单页面，用于独立调试 components/Vmaos 云机组件 */
export const VMAOS_DEMO_PATH = '/vmaos-demo';

/** VMAOS WebRTC 群控验证页：白名单页面，用于验证主控操作同步到从控 */
export const VMAOS_GROUP_DEMO_PATH = '/vmaos-group-demo';

/** 路由白名单：无需 token 即可访问的页面路径（登录页由守卫单独处理） */
/** 平台账号登录回调页：浏览器从平台登录页跳回本机后落在这里，用一次性票据换本机会话 */
export const CLOUD_CALLBACK_PATH = '/auth/cloud-callback';

/** 登录成功但没有被分配任何菜单时落到这里（OneCloud 里没给该账号分配 callfans-lite 的角色） */
export const NO_ACCESS_PATH = '/no-access';

export const ROUTER_WHITE_LIST = [
  NO_ACCESS_PATH,
  CLOUD_CALLBACK_PATH,
  REMOTE_CONTROL_PATH,
  VMAOS_DEMO_PATH,
  VMAOS_GROUP_DEMO_PATH,
];
