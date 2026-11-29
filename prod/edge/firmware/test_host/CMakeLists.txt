cmake_minimum_required(VERSION 3.16)
project(smart_scale_firmware_host_tests LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

enable_testing()

set(FW_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/..")

add_library(firmware_portable STATIC
    "${FW_ROOT}/components/scale_sensor/src/scale_filter.cpp"
    "${FW_ROOT}/components/face_embedder/src/face_embedder.cpp"
    "${FW_ROOT}/components/net_mqtt/src/protocol_codec.cpp"
    "${FW_ROOT}/main/fsm.cpp"
)

target_include_directories(firmware_portable PUBLIC
    "${FW_ROOT}/components/scale_sensor/include"
    "${FW_ROOT}/components/face_embedder/include"
    "${FW_ROOT}/components/net_mqtt/include"
    "${FW_ROOT}/main"
)

target_compile_options(firmware_portable PRIVATE -Wall -Wextra -Werror)

function(add_host_test name src)
    add_executable(${name} "${src}")
    target_link_libraries(${name} PRIVATE firmware_portable)
    target_compile_options(${name} PRIVATE -Wall -Wextra -Werror)
    add_test(NAME ${name} COMMAND ${name})
endfunction()

add_host_test(test_scale_filter test_scale_filter.cpp)
add_host_test(test_protocol_codec test_protocol_codec.cpp)
add_host_test(test_fsm test_fsm.cpp)
