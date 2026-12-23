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
#
# 另外 electron-builder 的 win-arm64 安装包是 32 位 NSIS 外壳：在 x64 Windows 上
# 也能双击运行，但模板只识别 ARM64 载荷，x64 上会解压出空目录（不报错），随后
# 快捷方式指向不存在的 CallFans Lite.exe。这里在 .onInit 阶段直接拦截架构不匹配
# 的安装包并提示下载正确架构。

!ifdef APP_ARM64
  !define CALLFANS_INSTALLER_ARCH "Windows ARM64"
!else
  !define CALLFANS_INSTALLER_ARCH "Windows x64"
!endif

!macro customInit
  !ifdef APP_ARM64
    ${IfNot} ${IsNativeARM64}
      MessageBox MB_ICONSTOP|MB_OK "当前安装包是 Windows ARM64 版本，但这台电脑不是 ARM64 架构。$\r$\n$\r$\n请下载 Windows x64 安装包（文件名以 -win-x64.exe 结尾）后重新安装。"
      Quit
    ${EndIf}
  !endif
  !ifdef APP_64
    ${IfNot} ${RunningX64}
      ${IfNot} ${IsNativeARM64}
        MessageBox MB_ICONSTOP|MB_OK "当前安装包是 Windows 64 位（x64）版本，但当前系统不是 64 位 Windows。$\r$\n$\r$\n请确认系统类型后下载对应架构的安装包。"
        Quit
      ${EndIf}
    ${EndIf}
  !endif
!macroend

!macro customInstall
  ${IfNot} ${FileExists} "$INSTDIR\${APP_EXECUTABLE_FILENAME}"
    # 安装文件不在预期位置（常见原因：安装包架构不匹配、被杀毒软件在解压后隔离了 exe，或安装不完整）。
    # 此时删除失效快捷方式，并阻止安装器用坏掉的路径自动启动。
    ClearErrors
    Delete "$newStartMenuLink"
    Delete "$newDesktopLink"
    StrCpy $launchLink ""
    MessageBox MB_ICONSTOP|MB_OK "未找到 $INSTDIR\${APP_EXECUTABLE_FILENAME}（安装包：${CALLFANS_INSTALLER_ARCH}）$\r$\n$\r$\n可能原因：安装包架构与电脑不匹配，或文件被杀毒软件隔离、安装不完整。$\r$\n请确认安装包为 Windows x64 版本，并把安装目录加入安全软件信任区后重新安装。"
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
