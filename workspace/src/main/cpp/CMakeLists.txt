
# For more information about using CMake with Android Studio, read the
# documentation: https://d.android.com/studio/projects/add-native-code.html.
# For more examples on how to use CMake, see https://github.com/android/ndk-samples.

# Sets the minimum CMake version required for this project.
cmake_minimum_required(VERSION 3.22.1)

# Declares the project name. The project name can be accessed via ${ PROJECT_NAME},
# Since this is the top level CMakeLists.txt, the project name is also accessible
# with ${CMAKE_PROJECT_NAME} (both CMake variables are in-sync within the top level
# build script scope).
project("workspace" LANGUAGES C CXX)

# Creates and names a library, sets it as either STATIC
# or SHARED, and provides the relative paths to its source code.
# You can define multiple libraries, and CMake builds them for you.
# Gradle automatically packages shared libraries with your APK.
add_library(${CMAKE_PROJECT_NAME} SHARED
        # List C/C++ source files with relative paths to this CMakeLists.txt.
        workspace.cpp)

# 工作区命令的启动闸门: 装好 seccomp 过滤器再 exec proot, 见 workspace_exec.c 的文件头。
#
# 必须同时满足三件事, 否则安装后拿不到可执行文件:
#   1. add_executable —— add_library 产出的是没有入口点的 ET_DYN, execve 会 ENOEXEC;
#   2. 产物名是 libworkspace_exec.so —— APK 只把 lib*.so 解压到 nativeLibraryDir,
#      而 Android 10 起应用私有目录里的文件不能 execve, nativeLibraryDir 是唯一可执行的位置;
#   3. 输出目录指向 CMAKE_LIBRARY_OUTPUT_DIRECTORY —— 与 SHARED 库落在同一处才会被打包。
#
# 只给 64 位 ABI 编: 32 位的 socket 走 socketcall, seccomp 拦不住 socket() 的域名,
# 装了也等于没装。其他 ABI 上没有这个产物, Kotlin 侧按「启动器缺失」拒绝执行 (fail closed)。
if(ANDROID_ABI STREQUAL "arm64-v8a" OR ANDROID_ABI STREQUAL "x86_64")
    add_executable(workspace_exec workspace_exec.c)
    set_target_properties(workspace_exec PROPERTIES
            OUTPUT_NAME "workspace_exec"
            PREFIX "lib"
            SUFFIX ".so"
            POSITION_INDEPENDENT_CODE ON
            RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")
    # 不链 liblog/libc++: 只用 bionic 的 write(2), 免得可执行文件在 nativeLibraryDir 里
    # 找不到 app 私有目录下的依赖库。这里不开 -Werror: 本机不编译, 一个没预料到的告警
    # 不该把整轮 CI 卡死。
    target_compile_options(workspace_exec PRIVATE -fPIE -Wall -Wextra)
    target_link_options(workspace_exec PRIVATE
            -pie
            -Wl,-z,noexecstack
            # Android 15 起有 16KB 页设备, 显式对齐比依赖 NDK 默认值稳
            -Wl,-z,max-page-size=16384)
endif()

# Specifies libraries CMake should link to your target library. You
# can link libraries from various origins, such as libraries defined in this
# build script, prebuilt third-party libraries, or Android system libraries.
target_link_libraries(${CMAKE_PROJECT_NAME}
        # List libraries link to the target library
        android
        log)
