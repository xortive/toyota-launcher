import Foundation
// Only the simple fan-speed step marker is authored here.
// Airflow/fan/header symbols: import-iso-icons.py. Labels and numerals are drawn with the app fonts.
let root = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "assets/icons"
let svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 64 44\" fill=\"currentColor\"><path d=\"M28.3 17L35.3 17L35.3 26L28.3 26Z\"/></svg>\n"
try svg.write(toFile:root+"/step.svg",atomically:true,encoding:.utf8)
print("Built step marker; use import-iso-icons.py for sourced ISO symbols")
