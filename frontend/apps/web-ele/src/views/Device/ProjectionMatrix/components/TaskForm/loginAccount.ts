export interface LoginAccountFields {
  account?: string;
  password?: string;
  twiceCheck?: string;
}

export interface LoginAccountInfo {
  accountPasswd?: null | string;
  appAccount?: null | string;
  twiceCheck?: null | string;
}

const FIELD_KEYS: Array<keyof LoginAccountFields> = [
  'account',
  'password',
  'twiceCheck',
];

const LOGIN_ACCOUNT_FIELD_RULES: Record<
  keyof LoginAccountFields,
  { labels: string[]; props: string[] }
> = {
  account: {
    props: [
      'appaccount',
      'account',
      'accountname',
      'useraccount',
      'loginaccount',
      'username',
    ],
    labels: [
      '账号',
      '帐户',
      '账户',
      '帐号',
      '用户账号',
      '登录账号',
      'account',
      'username',
    ],
  },
  password: {
    props: [
      'accountpasswd',
      'accountpassword',
      'password',
      'passwd',
      'pwd',
      'loginpassword',
    ],
    labels: ['密码', '账号密码', '登录密码', 'password'],
  },
  twiceCheck: {
    props: [
      'twicecheck',
      'twocheck',
      'twofactor',
      'twofactorcode',
      'twofactorsecret',
      'twofactorkey',
      'twofasecret',
      'twofaauth',
      '2fakey',
      '2fasecret',
      'googleauthkey',
      'googlekey',
      'totpsecret',
      'totpkey',
    ],
    labels: [
      '2fa密钥',
      '二次验证',
      '二次验证密钥',
      '两步验证',
      '谷歌验证',
      'totp',
    ],
  },
};

function normalizeFieldText(value: unknown) {
  return String(value ?? '')
    .toLowerCase()
    .replaceAll(/[\s_:：()（）*-]/g, '');
}

/** 登录任务动态表单里「账号 / 密码 / 2FA 密钥」字段的 prop 映射 */
export function resolveLoginAccountFields(
  columns: ReadonlyArray<Record<string, unknown>>,
): LoginAccountFields {
  const result: LoginAccountFields = {};
  for (const key of FIELD_KEYS) {
    const rule = LOGIN_ACCOUNT_FIELD_RULES[key];
    const hit = columns.find((col) => {
      const prop = normalizeFieldText(col?.prop);
      if (!prop) return false;
      const label = normalizeFieldText(col?.label);
      const isTwoFactorLabel =
        key === 'twiceCheck' &&
        (label.includes('2fa') ||
          label.includes('二次验证') ||
          label.includes('两步验证') ||
          label.includes('谷歌验证') ||
          label.includes('totp'));
      return (
        rule.props.includes(prop) ||
        rule.labels.includes(label) ||
        isTwoFactorLabel
      );
    });
    if (hit?.prop) result[key] = String(hit.prop);
  }
  return result;
}

/** 按动态字段映射回填账号/密码/2FA 密钥，只填充当前为空的字段 */
export function buildLoginAccountPatch(
  fields: LoginAccountFields,
  record: LoginAccountInfo | undefined,
  currentValues: Record<string, unknown>,
): Record<string, string> {
  if (!record) return {};
  const patch: Record<string, string> = {};
  const fillIfEmpty = (prop: string | undefined, value: unknown) => {
    if (!prop || value === undefined || value === null || value === '') return;
    const current = currentValues[prop];
    if (current === undefined || current === null || current === '') {
      patch[prop] = String(value);
    }
  };
  fillIfEmpty(fields.account, record.appAccount);
  fillIfEmpty(fields.password, record.accountPasswd);
  fillIfEmpty(fields.twiceCheck, record.twiceCheck);
  return patch;
}
