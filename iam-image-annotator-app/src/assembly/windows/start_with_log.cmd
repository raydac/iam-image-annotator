set "ANNOTATOR_HOME=%cd%"
set "LOG_FILE=%ANNOTATOR_HOME%/console.log"
set "JAVA_RUN=%ANNOTATOR_HOME%\jre\bin\java.exe"

echo JAVA_RUN=%JAVA_RUN% > "%LOG_FILE%"
echo ------JAVA_VERSION------ >> "%LOG_FILE%"
"%JAVA_RUN%" -version 2>> "%LOG_FILE%"
echo ------------------------ >> "%LOG_FILE%"

"%JAVA_RUN%" -Xmx4g -jar "%ANNOTATOR_HOME%\iamimageannotator.jar" %* 2>> "%LOG_FILE%"
