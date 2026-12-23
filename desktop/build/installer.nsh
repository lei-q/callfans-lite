# electron-builder NSIS 安装器自定义脚本（见 electron-builder.yml 的 nsis.include）。
#
# 升级安装时，旧版本如果卸载时保留了快捷方式（--keep-shortcuts），而新版本安装目录
# 又和旧版本不同（用户改过安装目录 / 旧快捷方式已失效），开始菜单或桌面快捷方式会
# 仍然指向旧目录。安装完成后「运行 CallFans Lite」会通过开始菜单快捷方式启动，
# Windows 于是弹出「快捷方式存在问题」（目标 CallFans Lite.exe 已更改或移动）。
#
# 这里在文件安装完成后统一按当前安装目录重建快捷方式，并让安装器自动启动时直接
# 执行安装目录里的 exe，不再依赖快捷方式是否有效；若 exe 被安全软件隔离/缺失，
# 明确给出提示，而不是留下一个指向不存在文件的快捷方式。

!macro customInstall
  ${IfNot} ${FileExists} "$INSTDIR\${APP_EXECUTABLE_FILENAME}"
    # 安装文件不在预期位置（常见原因：杀毒软件在解压后立刻隔离了 exe）。
    # 此时删除失效快捷方式，并阻止安装器用坏掉的路径自动启动。
    ClearErrors
    Delete "$newStartMenuLink"
    Delete "$newDesktopLink"
    StrCpy $launchLink ""
    MessageBox MB_ICONSTOP|MB_OK "未找到 $INSTDIR\${APP_EXECUTABLE_FILENAME}$\r$\n$\r$\n文件可能被杀毒软件隔离或安装不完整。请把安装目录加入安全软件信任区后重新安装。"
  ${Else}
    !ifndef DO_NOT_CREATE_START_MENU_SHORTCUT
      ClearErrors
      Delete "$newStartMenuLink"
      CreateShortCut "$newStartMenuLink" "$INSTDIR\${APP_EXECUTABLE_FILENAME}" "" "$INSTDIR\${APP_EXECUTABLE_FILENAME}" 0 "" "" "${APP_DESCRIPTION}"
      ClearErrors
      WinShell::SetLnkAUMI "$newStartMenuLink" "${APP_ID}"
    !endif

    !ifndef DO_NOT_CREATE_DESKTOP_SHORTCUT
      ClearErrors
      Delete "$newDesktopLink"
      CreateShortCut "$newDesktopLink" "$INSTDIR\${APP_EXECUTABLE_FILENAME}" "" "$INSTDIR\${APP_EXECUTABLE_FILENAME}" 0 "" "" "${APP_DESCRIPTION}"
      ClearErrors
      WinShell::SetLnkAUMI "$newDesktopLink" "${APP_ID}"
      System::Call 'Shell32::SHChangeNotify(i 0x8000000, i 0, i 0, i 0)'
    !endif

    # 自动启动（安装完成页勾选运行、静默更新）直接用 exe，避免 ShellExecute 解析到旧快捷方式
    StrCpy $launchLink "$INSTDIR\${APP_EXECUTABLE_FILENAME}"
  ${EndIf}
!macroend
