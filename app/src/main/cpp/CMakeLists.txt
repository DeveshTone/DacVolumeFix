cmake_minimum_required(VERSION 3.22.1)
project("dac_reset")

add_library(dac_reset SHARED usb_reset.c)
target_link_options(dac_reset PRIVATE "-Wl,-z,max-page-size=16384")
