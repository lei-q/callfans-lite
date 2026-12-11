-- 应用功能图标：给 social_app_form 按功能类别/名称分配一套随包图标（lite/functionlogo，启动时释放到 storage/social-media）。
-- 只替换空值和历史缺失的图标，保留用户自己上传的图标。

UPDATE social_app_form
SET logo_path = CASE
    WHEN program_name LIKE '%信息同步%' THEN 'social/oss/view/fn-sync.png'
    WHEN program_name LIKE '%权限%' THEN 'social/oss/view/fn-permission.png'
    WHEN program_name LIKE '%信息修改%' OR program_name LIKE '%个人信息设置%' THEN 'social/oss/view/fn-edit.png'
    WHEN program_name LIKE '%私信%' THEN 'social/oss/view/fn-dm.png'
    WHEN program_name LIKE '%点赞%' THEN 'social/oss/view/fn-like.png'
    WHEN program_name LIKE '%关注%' THEN 'social/oss/view/fn-follow.png'
    WHEN program_name LIKE '%直播%' THEN 'social/oss/view/fn-live.png'
    WHEN program_name LIKE '%评论%' OR program_name LIKE '%互动%' OR program_name LIKE '%楼中楼%' THEN 'social/oss/view/fn-comment.png'
    WHEN program_name LIKE '%采集%' OR program_name LIKE '%收集%' OR program_name LIKE '%抓取%' OR program_name LIKE '%搜索%'
         OR program_name LIKE '%线索%' OR program_name LIKE '%挖掘%' OR program_name LIKE '%抽查%' THEN 'social/oss/view/fn-collect.png'
    WHEN program_category = 'YH' OR program_name LIKE '%养号%' OR program_name LIKE '%冷启动%' THEN 'social/oss/view/fn-nurture.png'
    WHEN program_category = 'FT' OR program_name LIKE '%发帖%' OR program_name LIKE '%发布%' OR program_name LIKE '%Reel%'
         OR program_name LIKE '%Post%' OR program_name LIKE '%动态%' OR program_name LIKE '%图文%' OR program_name LIKE '%视频%'
         OR program_name LIKE '%图片%' OR program_name LIKE '%文本%' OR program_name LIKE '%酷图%' THEN 'social/oss/view/fn-publish.png'
    WHEN program_category = 'PL' THEN 'social/oss/view/fn-comment.png'
    WHEN program_category = 'COLLECT' THEN 'social/oss/view/fn-collect.png'
    ELSE 'social/oss/view/fn-default.png'
    END
WHERE deleted = 0
  AND (
    logo_path IS NULL
    OR logo_path = ''
    OR logo_path IN (
        'social/oss/view/1795419482075jui66.png',
        'social/oss/view/1776406702198YyqSw.png',
        'social/oss/view/1795598367191n9oex.png',
        'social/oss/view/1795597889041ndwua.png'
    )
  );
