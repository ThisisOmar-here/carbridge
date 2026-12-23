#!/usr/bin/env bash
# Runs the desktop checks. Needs a JDK (17 or newer) and nothing else.
set -euo pipefail
cd "$(dirname "$0")"
src=src/dev/car/bridge
mkdir -p build/tests
javac -encoding UTF-8 -d build/tests \
  $src/{BoxFrames,SignalTrial,Obd,Car,Elm,JanFrames,UnitFrames,CarList,Unified,Sensors,HiworldFrames,FlowRouter,FlowLearner,ScreenFlow,FuelRouter,NumberLearner,SpeedMix,CarHold,TyreScreen,CamryCodes}.java \
  $(find tests -name '*.java')
java -cp build/tests dev.car.bridge.Checks
