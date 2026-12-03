import { $t } from '@vben/locales';

import { isIpOrDomain } from '#/utils/network-host';

const validInfo = {
  // 正整数
  positiveInteger: (_rule, value, callback) => {
    if (!/(^[1-9]\d*$)/.test(value)) {
      callback(new Error($t('common.pleaseEnterPositiveInteger')));
    } else {
      callback();
    }
  },
  // 关键字校验
  keyWord: (_rule, value, callback) => {
    if (!(value && value.length)) {
      callback();
      return true;
    }

    if (!/^(?:([^;\r\n；]{1,100})(?:[;\r\n；]|$)){1,5}$/.test(value)) {
      callback(new Error($t('common.maxInput5GroupsKeywords')));
    } else {
      callback();
    }
  },

  // 网址校验
  url: (_rule, value, callback) => {
    if (!(value && value.length)) {
      callback();
      return true;
    }

    if (
      !/^(https?:\/\/)?(www\.)?[-a-zA-Z0-9@:%._\+~#=]{1,256}\.[a-zA-Z0-9()]{1,6}\b([-a-zA-Z0-9()@:%_\+.~#?&//=]*)$/.test(
        value,
      )
    ) {
      callback(new Error($t('common.pleaseEnterValidUrl')));
    } else {
      callback();
    }
  },

  // 时间范围
  numOrRange: (_rule, value, callback) => {
    if (!(value && value.length)) {
      callback();
      return true;
    }
    const match = value.match(/^\d+(\-\d+)?$/);
    if (!match) {
      callback(new Error($t('common.formatErrorPositiveIntegerOrRange')));
      return false;
    }

    const [fullMatch, range] = match;
    const parts = range ? fullMatch.split('-') : [fullMatch];
    const [first, second] = parts;

    if (!second) {
      callback();
      return true;
    }

    const numFirst = Number.parseInt(first, 10);
    const numSecond = Number.parseInt(second, 10);

    if (numFirst < numSecond) {
      callback();
    } else {
      callback(new Error($t('common.rangeFormatError')));
    }
  },

  // 博主id
  upId: (_rule, value, callback) => {
    if (!/^#.+/.test(value)) {
      callback(new Error($t('common.formatErrorMustStartWithHash')));
    } else {
      callback();
    }
  },

  // 英文
  minLength10: (_rule, value, callback) => {
    if (value && value.length < 10) {
      callback(
        new Error($t('common.contentLengthMustBeGreaterThan', { min: 10 })),
      );
    } else {
      callback();
    }
  },

  maxLength20: (_rule, value, callback) => {
    if (value && value.length >= 20) {
      callback(new Error($t('common.contentLengthExceedsLimit', { max: 20 })));
    } else {
      callback();
    }
  },

  maxLength50: (_rule, value, callback) => {
    if (value && value.length >= 50) {
      callback(new Error($t('common.contentLengthExceedsLimit', { max: 50 })));
    } else {
      callback();
    }
  },

  // 用户名校验
  name: (_rule, value, callback) => {
    if (value && value.length === 1) {
      callback(
        new Error($t('common.contentLengthMustBeGreaterThan', { min: 2 })),
      );
    } else if (!/^[a-zA-Z0-9_@\u4e00-\u9fff]+$/.test(value)) {
      callback(
        new Error(
          $t('common.formatErrorOnlyChineseLettersNumbersUnderscoreAt'),
        ),
      );
    } else {
      callback();
    }
  },

  // 邮箱
  email: (_rule, value, callback) => {
    if (!(value && value.length)) {
      callback();
      return true;
    }

    if (!/^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/.test(value)) {
      callback(new Error($t('common.formatErrorCheckEmail')));
    } else {
      callback();
    }
  },
  // 英文
  english: (_rule, value, callback) => {
    if (!/^[a-zA-Z0-9_]+$/.test(value)) {
      callback(new Error($t('common.formatErrorOnlyLettersNumbersUnderscore')));
    } else {
      callback();
    }
  },
  // ip 或域名
  ip: (_rule, value, callback) => {
    if (!(value && value.length)) {
      callback();
      return true;
    }

    if (!isIpOrDomain(value)) {
      callback(new Error($t('netWorkConfig.ipFormatError')));
    } else {
      callback();
    }
  },
};
export default function validator(key = 'positiveInteger') {
  return {
    validator: validInfo[key],
  };
}
