import { $t } from '@vben/locales';

import { AccountType, GenderType } from '#/dic-data/index';
import validator from '#/utils/validator';

const requiredRule = (message) => ({
  message,
  required: true,
  trigger: 'blur',
});

export const dataColumns = () => ({
  FACEBOOK: {
    formColnums: [
      {
        label: $t('account.userInfo.userName'),
        maxLength: 24,
        prop: 'userName',
        rules: [requiredRule($t('account.userInfo.userNameRequired')), validator('name')],
        type: 'input',
      },
      {
        label: $t('account.userInfo.firstName'),
        maxLength: 30,
        prop: 'nickName',
        rules: [requiredRule($t('account.userInfo.firstNameRequired')), validator('name')],
        type: 'input',
      },
      {
        label: $t('account.userInfo.gender'),
        prop: 'gender',
        type: 'radio',
        options: GenderType(),
      },
      { label: $t('account.userInfo.profile'), maxLength: 80, prop: 'profile', type: 'textarea' },
      { label: $t('account.userInfo.birthday'), disableFuture: true, prop: 'birthday', type: 'date' },
      { label: $t('account.userInfo.interest'), prop: 'interest', type: 'input' },
      { label: $t('account.userInfo.accessionDate'), prop: 'accessionDate', type: 'input', disabled: true },
    ],
    columns: [
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.likesCount'), prop: 'totalLikes' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
      { label: $t('account.userInfo.postsCount'), prop: 'totalVideoPosted' },
      { label: $t('account.userInfo.sharesCount'), prop: 'totalShare' },
      { label: $t('account.userInfo.totalFriends'), prop: 'totalFriends' },
      { label: $t('account.userInfo.viewsCount'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.totalVisits'), prop: 'totalVisits' },
    ],
    eChartsColnums: [
      { label: $t('account.userInfo.date'), prop: 'accountDate' },
      { label: $t('account.userInfo.activeTime'), prop: 'totalActiveTime' },
      { label: $t('account.userInfo.likesCount'), prop: 'totalLikes' },
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.publishedPosts'), prop: 'totalPost' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
      { label: $t('account.userInfo.viewsCount'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.totalVisits'), prop: 'totalVisits' },
    ],
  },
  INS: {
    formColnums: [
      {
        label: $t('account.userInfo.userName'),
        maxLength: 24,
        prop: 'userName',
        rules: [requiredRule($t('account.userInfo.userNameRequired')), validator('name')],
        type: 'input',
      },
      {
        label: $t('account.userInfo.nickName'),
        maxLength: 30,
        prop: 'nickName',
        rules: [requiredRule($t('account.userInfo.nickNameRequired')), validator('name')],
        type: 'input',
      },
      { label: $t('account.userInfo.profile'), maxLength: 80, prop: 'profile', type: 'textarea' },
      {
        label: $t('account.userInfo.accountType'),
        prop: 'accountType',
        type: 'select',
        options: AccountType(),
      },
      { label: $t('account.userInfo.email'), prop: 'email', rules: [validator('email')], type: 'input' },
    ],
    columns: [
      { label: $t('account.userInfo.totalFans'), prop: 'totalFans' },
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.totalLikes'), prop: 'totalLikes' },
      { label: $t('account.userInfo.totalVideoPosted'), prop: 'totalVideoPosted' },
      { label: $t('account.userInfo.totalVideoViewing'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.totalComments'), prop: 'totalComments' },
      { label: $t('account.userInfo.totalShare'), prop: 'totalShare' },
    ],
    eChartsColnums: [
      { label: $t('account.userInfo.date'), prop: 'accountDate' },
      { label: $t('account.userInfo.activeTime'), prop: 'totalActiveTime' },
      { label: $t('account.userInfo.likesCount'), prop: 'totalLikes' },
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.totalVideoViewing'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.publishedVideos'), prop: 'totalPost' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
      { label: $t('account.userInfo.sharesCount'), prop: 'totalShare' },
    ],
  },
  TIKTOK: {
    formColnums: [
      {
        label: $t('account.userInfo.userName'),
        maxLength: 24,
        prop: 'userName',
        rules: [requiredRule($t('account.userInfo.userNameRequired')), validator('name')],
        type: 'input',
      },
      {
        label: $t('account.userInfo.nickName'),
        maxLength: 30,
        prop: 'nickName',
        rules: [requiredRule($t('account.userInfo.nickNameRequired')), validator('name')],
        type: 'input',
      },
      { label: $t('account.userInfo.profile'), maxLength: 80, prop: 'profile', type: 'textarea' },
      {
        label: $t('account.userInfo.accountType'),
        prop: 'accountType',
        type: 'select',
        options: AccountType(),
      },
      { label: $t('account.userInfo.email'), prop: 'email', rules: [validator('email')], type: 'input' },
    ],
    columns: [
      { label: $t('account.userInfo.totalFans'), prop: 'totalFans' },
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.totalLikes'), prop: 'totalLikes' },
      { label: $t('account.userInfo.totalVideoPosted'), prop: 'totalVideoPosted' },
      { label: $t('account.userInfo.totalVideoViewing'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.totalComments'), prop: 'totalComments' },
      { label: $t('account.userInfo.totalShare'), prop: 'totalShare' },
    ],
    eChartsColnums: [
      { label: $t('account.userInfo.date'), prop: 'accountDate' },
      { label: $t('account.userInfo.activeTime'), prop: 'totalActiveTime' },
      { label: $t('account.userInfo.likesCount'), prop: 'totalLikes' },
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.totalVideoViewing'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.publishedVideos'), prop: 'totalPost' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
      { label: $t('account.userInfo.sharesCount'), prop: 'totalShare' },
    ],
  },
  TWITTER: {
    formColnums: [
      {
        label: $t('account.userInfo.userName'),
        maxLength: 24,
        prop: 'userName',
        rules: [requiredRule($t('account.userInfo.userNameRequired')), validator('name')],
        type: 'input',
      },
      {
        label: $t('account.userInfo.nickName'),
        maxLength: 30,
        prop: 'nickName',
        rules: [requiredRule($t('account.userInfo.nickNameRequired')), validator('name')],
        type: 'input',
      },
      { label: $t('account.userInfo.profile'), maxLength: 80, prop: 'profile', type: 'textarea' },
      { label: $t('account.userInfo.location'), prop: 'location', type: 'input' },
      { label: $t('account.userInfo.webSiteLink'), prop: 'webSiteLink', rules: [validator('url')], type: 'input' },
      { label: $t('account.userInfo.birthday'), disableFuture: true, prop: 'birthday', type: 'date' },
      { label: $t('account.userInfo.createDate'), prop: 'accessionDate', type: 'input' },
    ],
    columns: [
      { label: $t('account.userInfo.fansCount'), prop: 'totalFans' },
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.totalLikes'), prop: 'totalLikes' },
      { label: $t('account.userInfo.tweetsCount'), prop: 'totalVideoPosted' },
      { label: $t('account.userInfo.retweetsCount'), prop: 'totalRetweets' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
    ],
    eChartsColnums: [
      { label: $t('account.userInfo.date'), prop: 'accountDate' },
      { label: $t('account.userInfo.activeTime'), prop: 'totalActiveTime' },
      { label: $t('account.userInfo.likesCount'), prop: 'totalLikes' },
      { label: $t('account.userInfo.totalFollows'), prop: 'totalFollows' },
      { label: $t('account.userInfo.publishedTweets'), prop: 'totalPost' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
      { label: $t('account.userInfo.retweetsCount'), prop: 'totalRetweets' },
    ],
  },
  YOUTUBE: {
    formColnums: [
      {
        label: $t('account.userInfo.userName'),
        maxLength: 24,
        prop: 'userName',
        rules: [requiredRule($t('account.userInfo.userNameRequired')), validator('name')],
        type: 'input',
      },
      { label: $t('account.userInfo.profile'), maxLength: 80, prop: 'profile', type: 'textarea' },
      { label: $t('account.userInfo.channelUrl'), prop: 'channelUrl', rules: [validator('url')], type: 'input' },
      { label: $t('account.userInfo.email'), prop: 'email', rules: [validator('email')], type: 'input' },
      { label: $t('account.userInfo.countryRegion'), prop: 'address', type: 'input' },
      { label: $t('account.userInfo.accessionDate'), prop: 'accessionDate', type: 'input', disabled: true },
    ],
    columns: [
      { label: $t('account.userInfo.subscriberCount'), prop: 'totalFans' },
      { label: $t('account.userInfo.likesCount'), prop: 'totalLikes' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
      { label: $t('account.userInfo.postsCount'), prop: 'totalVideoPosted' },
      { label: $t('account.userInfo.sharesCount'), prop: 'totalShare' },
      { label: $t('account.userInfo.viewsCount'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.totalViewingTimes'), prop: 'totalViewingTimes' },
    ],
    eChartsColnums: [
      { label: $t('account.userInfo.date'), prop: 'accountDate' },
      { label: $t('account.userInfo.activeTime'), prop: 'totalActiveTime' },
      { label: $t('account.userInfo.likesCount'), prop: 'totalLikes' },
      { label: $t('account.userInfo.subscriberCount'), prop: 'totalFans' },
      { label: $t('account.userInfo.postsCount'), prop: 'totalPost' },
      { label: $t('account.userInfo.commentsCount'), prop: 'totalComments' },
      { label: $t('account.userInfo.viewsCount'), prop: 'totalVideoViewing' },
      { label: $t('account.userInfo.sharesCount'), prop: 'totalShare' },
    ],
  },
});

export function buildRulesByColumns(columns = []) {
  const rules = {};
  columns.forEach((item) => {
    const fieldRules = [];
    if (item.rules?.length) {
      fieldRules.push(...item.rules);
    }
    if (fieldRules.length) rules[item.prop] = fieldRules;
  });
  return rules;
}
