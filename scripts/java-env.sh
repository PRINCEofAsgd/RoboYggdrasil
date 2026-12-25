#!/bin/sh
# 在仓库根目录用 . ./scripts/java-env.sh 加载，供当前 Shell 和 Make 配方共用。
# 先检查候选目录，失败时保留调用者的 JAVA_HOME 和 PATH。
_robo_jdk=${JDK25_HOME:-}
if [ -z "$_robo_jdk" ]; then
    if [ -x /usr/libexec/java_home ]; then
        _robo_jdk=$(/usr/libexec/java_home -F -v 25 2>/dev/null) || _robo_jdk=${JAVA_HOME:-}
    else
        _robo_jdk=${JAVA_HOME:-}
    fi
fi

if [ -z "$_robo_jdk" ] || [ ! -x "$_robo_jdk/bin/java" ] ||
    [ ! -x "$_robo_jdk/bin/javac" ] ||
    ! "$_robo_jdk/bin/java" --version 2>&1 | grep -Eq '^(openjdk|java) 25([. +-]|$)' ||
    ! "$_robo_jdk/bin/javac" -version 2>&1 | grep -Eq '^javac 25([. +-]|$)'; then
    printf '%s\n' '需要完整的 JDK 25。请安装或用 JDK25_HOME 指定其安装目录。' >&2
    unset _robo_jdk
    return 1
fi

export JAVA_HOME="$_robo_jdk"
unset _robo_jdk
case "$PATH" in
    "$JAVA_HOME/bin"|"$JAVA_HOME/bin:"*) ;;
    *) export PATH="$JAVA_HOME/bin:$PATH" ;;
esac
