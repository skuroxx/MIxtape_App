#!/bin/sh
set -e
cd "$(dirname "$0")/.."
g++ -std=c++20 -O2 -Wall -Wextra -I. tests/dsd_test.cpp DsdDecimator.cpp -o /tmp/dsd_test && /tmp/dsd_test
