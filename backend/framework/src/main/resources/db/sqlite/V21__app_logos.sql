-- 应用图标：把随包提供的图标（backend/admin/src/main/resources/lite/applogo，启动时释放到 storage/social-media）对应到各应用。
-- 只按应用 id 更新 logo_path；图标文件由 LiteBundledAssets 释放。未提供图标的应用（抖音等）保持原值。
-- LinkedIn
UPDATE social_application_management SET logo_path = 'social/oss/view/1795419349709anm4e.png' WHERE id IN (1914227029104939009, 1914226764851204098);
-- @@
-- Threads
UPDATE social_application_management SET logo_path = 'social/oss/view/179541936167454ez6.png' WHERE id IN (2054084623566364675);
-- @@
-- 微博
UPDATE social_application_management SET logo_path = 'social/oss/view/1795419368317p6gmj.png' WHERE id IN (1896845099699142658, 1948663593734004737);
-- @@
-- 酷安
UPDATE social_application_management SET logo_path = 'social/oss/view/1795419375152cfyai.png' WHERE id IN (1992837837820760066);
-- @@
-- 快手
UPDATE social_application_management SET logo_path = 'social/oss/view/17954193995166po7q.png' WHERE id IN (2054084623566364673);
-- @@
-- Facebook
UPDATE social_application_management SET logo_path = 'social/oss/view/1795419602291yfp41.png' WHERE id IN (1866860992886112257);
-- @@
-- X
UPDATE social_application_management SET logo_path = 'social/oss/view/1795419631548ol9c3.png' WHERE id IN (1869588401498497026);
-- @@
-- YouTube
UPDATE social_application_management SET logo_path = 'social/oss/view/1795419640892pjltv.png' WHERE id IN (1874008788655390721);
-- @@
-- 小红书
UPDATE social_application_management SET logo_path = 'social/oss/view/1795419649030ayc5q.png' WHERE id IN (1894230222988058625);
-- @@
-- INS
UPDATE social_application_management SET logo_path = 'social/oss/view/17954196556424jcpd.png' WHERE id IN (1876806174763102210);
-- @@
-- TikTok
UPDATE social_application_management SET logo_path = 'social/oss/view/17954196723665nt57.png' WHERE id IN (1866687481668411393);
