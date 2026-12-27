package main

import (
	"fmt"
	"log"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"unsafe"
)

//go:generate goversioninfo -gofile=versioninfo.go -o=resource_windows.syso

const (
	ERROR_ALREADY_EXISTS = 183
	GUI_JDK_PATH         = "\\jre\\bin\\javaw.exe"
	CLI_JDK_PATH         = "\\jre\\bin\\java.exe"
	JAR_FILE             = "\\iamimageannotator.jar"
	MUTEX                = "iam-image-annotator"
	HEAP_FLAG            = "-Xmx4g"
)

var (
	kernel32        = syscall.NewLazyDLL("kernel32.dll")
	procCreateMutex = kernel32.NewProc("CreateMutexW")
)

func createMutex(name string) (uintptr, error) {
	ret, _, err := procCreateMutex.Call(
		0,
		0,
		uintptr(unsafe.Pointer(syscall.StringToUTF16Ptr(name))),
	)
	switch int(err.(syscall.Errno)) {
	case 0:
		return ret, nil
	default:
		return ret, err
	}
}

func isCliLauncher(executablePath string) bool {
	name := strings.ToLower(filepath.Base(executablePath))
	return strings.Contains(name, "-cli")
}

func main() {
	fmt.Printf("%v %v\n%v\n", versionInfo.StringFileInfo.ProductName, versionInfo.StringFileInfo.ProductVersion, versionInfo.StringFileInfo.LegalCopyright)

	path, err := os.Executable()
	if err != nil {
		log.Fatal(err)
	}

	cliMode := isCliLauncher(path)
	if !cliMode && MUTEX != "" {
		fmt.Printf("Trying create mutex\n")
		_, mutexErr := createMutex(MUTEX)
		if mutexErr != nil {
			if n := int(mutexErr.(syscall.Errno)); n != ERROR_ALREADY_EXISTS {
				fmt.Printf("CreateMutex error should be %d, got %d", ERROR_ALREADY_EXISTS, n)
				log.Fatal(mutexErr)
			} else {
				fmt.Printf("Application already started....")
				os.Exit(1)
			}
		}
	}

	baseFolder := filepath.Dir(path)
	javaPath := GUI_JDK_PATH
	if cliMode {
		javaPath = CLI_JDK_PATH
	}

	args := append([]string{HEAP_FLAG, "-jar", baseFolder + JAR_FILE}, os.Args[1:]...)
	cmd := exec.Command(baseFolder+javaPath, args...)
	if cliMode {
		cmd.Stdin = os.Stdin
		cmd.Stdout = os.Stdout
		cmd.Stderr = os.Stderr
	}

	fmt.Printf("Starting application...\n")
	err = cmd.Start()
	if err != nil {
		log.Fatal(err)
	}
	fmt.Printf("Waiting session end...\n")
	err = cmd.Wait()
	if err != nil {
		fmt.Printf("Application completed with status: %v", err)
		if exitErr, ok := err.(*exec.ExitError); ok {
			os.Exit(exitErr.ExitCode())
		}
		log.Fatal(err)
	}
}
