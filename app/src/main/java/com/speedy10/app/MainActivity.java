
Run gradle assembleDebug
Starting a Gradle Daemon (subsequent builds will be faster)
> Task :app:preBuild UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:mergeDebugNativeDebugMetadata NO-SOURCE
> Task :app:javaPreCompileDebug
> Task :app:generateDebugResValues
> Task :app:mapDebugSourceSetPaths
> Task :app:checkDebugAarMetadata
> Task :app:generateDebugResources
> Task :app:packageDebugResources
> Task :app:createDebugCompatibleScreenManifests
> Task :app:extractDeepLinksDebug
> Task :app:parseDebugLocalResources
> Task :app:mergeDebugResources
> Task :app:processDebugMainManifest
> Task :app:processDebugManifest
> Task :app:mergeDebugShaders
> Task :app:compileDebugShaders NO-SOURCE
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:mergeDebugAssets
> Task :app:compressDebugAssets
> Task :app:processDebugJavaRes NO-SOURCE
> Task :app:processDebugManifestForPackage
> Task :app:checkDebugDuplicateClasses
> Task :app:mergeDebugJavaResource
> Task :app:processDebugResources
> Task :app:desugarDebugFileDependencies
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:461: error: cannot find symbol
                errorLayout.setVisibility(View.GONE);
                                          ^
  symbol: variable View
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:462: error: cannot find symbol
                webView.setVisibility(View.VISIBLE);
                                      ^
  symbol: variable View
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:471: error: cannot find symbol
                errorLayout.setVisibility(View.GONE);
                                          ^
  symbol: variable View
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:472: error: cannot find symbol
                webView.setVisibility(View.VISIBLE);
                                      ^
  symbol: variable View
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:531: error: cannot find symbol
            errorLayout.setVisibility(View.GONE);
                                      ^
  symbol:   variable View
  location: class MainActivity
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:532: error: cannot find symbol
            webView.setVisibility(View.VISIBLE);
                                  ^
  symbol:   variable View
  location: class MainActivity
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:545: error: cannot find symbol
        webView.setVisibility(View.GONE);
                              ^
  symbol:   variable View
  location: class MainActivity
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:553: error: cannot find symbol
            errorLayout.setVisibility(View.VISIBLE);
                                      ^
  symbol:   variable View
  location: class MainActivity
/home/runner/work/ssc-fushi-predict/ssc-fushi-predict/app/src/main/java/com/speedy10/app/MainActivity.java:581: error: cannot find symbol
                webView.getVisibility() == View.VISIBLE &&
                                           ^
  symbol:   variable View
  location: class MainActivity
Note: Some input files use or override a deprecated API.
Note: Recompile with -Xlint:deprecation for details.
9 errors

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugJavaWithJavac'.
> Compilation failed; see the compiler error output for details.

* Try:
> Run with --info option to get more log output.
> Run with --scan to get full insights.

BUILD FAILED in 14s

> Task :app:compileDebugJavaWithJavac FAILED
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/__run-1796464680922.json
21 actionable tasks: 21 executed
Error: Process completed with exit code 1.