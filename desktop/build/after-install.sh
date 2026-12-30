#!/bin/bash
# 安装后置脚本（替代 electron-builder 默认模板）：
# 只做应用入口链接与 chrome-sandbox 权限；不再重复执行 update-mime-database / update-desktop-database
# （dpkg 自己的 mime-support / desktop-file-utils 触发器已经会执行一次，重复执行会明显拖慢每次升级）。

if type update-alternatives >/dev/null 2>&1; then
    if [ -L '/usr/bin/callfans-lite' -a -e '/usr/bin/callfans-lite' -a "`readlink '/usr/bin/callfans-lite'`" != '/etc/alternatives/callfans-lite' ]; then
        rm -f '/usr/bin/callfans-lite'
    fi
    update-alternatives --install '/usr/bin/callfans-lite' 'callfans-lite' '/opt/CallFans Lite/callfans-lite' 100 || ln -sf '/opt/CallFans Lite/callfans-lite' '/usr/bin/callfans-lite'
else
    ln -sf '/opt/CallFans Lite/callfans-lite' '/usr/bin/callfans-lite'
fi

# Check if user namespaces are supported by the kernel and working with a quick test:
if ! { [[ -L /proc/self/ns/user ]] && unshare --user true; }; then
    # Use SUID chrome-sandbox only on systems without user namespaces:
    chmod 4755 '/opt/CallFans Lite/chrome-sandbox' || true
else
    chmod 0755 '/opt/CallFans Lite/chrome-sandbox' || true
fi
