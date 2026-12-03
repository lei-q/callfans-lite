#!/usr/bin/env bash
# 本机开发环境：使用 IntelliJ 自带的 JDK 与 Maven（本机没有单独安装）。
# 用法：source scripts/dev-env.sh
IDEA="/Applications/IntelliJ IDEA.app/Contents"
export JAVA_HOME="$IDEA/jbr/Contents/Home"
export PATH="$JAVA_HOME/bin:$IDEA/plugins/maven/lib/maven3/bin:$PATH"
echo "java: $(java -version 2>&1 | head -1)"
echo "mvn : $(mvn -v 2>&1 | head -1)"
