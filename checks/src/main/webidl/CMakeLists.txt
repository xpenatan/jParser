cmake_minimum_required(VERSION 3.20)
project(jparser_binder_consumer LANGUAGES CXX)

add_executable(binder-smoke "${GENERATED}/webidl/check.cpp")
target_compile_features(binder-smoke PRIVATE cxx_std_20)
target_compile_options(binder-smoke PRIVATE -pthread -fwasm-exceptions -sWASM_LEGACY_EXCEPTIONS=0)
target_include_directories(binder-smoke PRIVATE "${GLUE}" "${SDK}/include")
unset(testlib CACHE)
find_library(testlib NAMES testlib PATHS "${SDK}/lib" NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH REQUIRED)
target_link_libraries(binder-smoke PRIVATE "${testlib}")
target_link_options(binder-smoke PRIVATE --no-entry -pthread -fwasm-exceptions -sWASM_LEGACY_EXCEPTIONS=0 -sMODULARIZE=1 -sENVIRONMENT=node
    -sEXPORTED_FUNCTIONS=_malloc,_free -sEXPORTED_RUNTIME_METHODS=UTF8ToString,HEAP8,HEAP16,HEAP32,HEAPF32
    --post-js "${GLUE}/binder.js")
set_property(TARGET binder-smoke APPEND PROPERTY LINK_DEPENDS "${GLUE}/binder.js")
