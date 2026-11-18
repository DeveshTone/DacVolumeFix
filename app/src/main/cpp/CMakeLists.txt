cmake_minimum_required(VERSION 3.22.1)
project("dac_reset")

add_library(dac_reset SHARED usb_reset.c)
target_link_libraries(dac_reset log)
