#!/bin/bash
set -euo pipefail
out=$1
sandbox="$out/sandbox"
mkdir -p "$sandbox"/{plugins/check/lib,check/META-INF,fixture/.idea,fixture/src/demo}
cp -R "$out/callflow-idea" "$sandbox/plugins/"
cd "$sandbox"
cat > check/META-INF/plugin.xml <<'XML'
<idea-plugin>
  <id>local.callflow.smoke</id><name>CallFlow Smoke Tests</name><version>1</version><vendor>Local</vendor>
  <depends>local.callflow.idea</depends><depends>com.intellij.java</depends>
  <extensions defaultExtensionNs="com.intellij">
    <appStarter id="callflowTest" implementation="smoke.Check"/>
  </extensions>
</idea-plugin>
XML
"$IDEA_HOME/jbr/Contents/Home/bin/javac" -proc:none -classpath "$2:$out/classes" -d check "$OLDPWD/src/test/Check.java"
jar cf plugins/check/lib/check.jar -C check .
cp "$OLDPWD/src/test/Entry.java" fixture/src/demo/
cp "$OLDPWD/examples/demo/CheckoutController.java" fixture/src/demo/
cat > fixture/.idea/modules.xml <<'XML'
<project version="4"><component name="ProjectModuleManager"><modules>
<module fileurl="file://$PROJECT_DIR$/fixture.iml" filepath="$PROJECT_DIR$/fixture.iml" />
</modules></component></project>
XML
cat > fixture/fixture.iml <<'XML'
<module type="JAVA_MODULE" version="4"><component name="NewModuleRootManager" inherit-compiler-output="true">
<content url="file://$MODULE_DIR$"><sourceFolder url="file://$MODULE_DIR$/src" isTestSource="false" /></content>
<orderEntry type="sourceFolder" forTests="false" /></component></module>
XML
cp "$IDEA_HOME/bin/idea.vmoptions" test.vmoptions
printf '\n-Didea.config.path=%s/config\n-Didea.plugins.path=%s/plugins\n-Didea.system.path=%s/system\n-Didea.log.path=%s/log\n-Djava.awt.headless=true\n-Didea.is.internal=false\n' "$PWD" "$PWD" "$PWD" "$PWD" >> test.vmoptions
IDEA_VM_OPTIONS="$PWD/test.vmoptions" "$IDEA_HOME/MacOS/idea" callflowTest "$PWD/fixture"
