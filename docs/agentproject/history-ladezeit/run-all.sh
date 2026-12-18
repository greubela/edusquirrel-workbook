#!/bin/bash
cd /home/user/edusquirrel-workbook/tmp/work/history-load
for rep in 1 2; do for N in 0 300 1000 5000; do
  URL0=http://localhost:4174/primmPythonWorkbook/ timeout 600 node editor.mjs $N vor897 || echo "FAIL vor897 $N"
  URL0=http://localhost:4173/primmPythonWorkbook/ timeout 600 node editor.mjs $N main || echo "FAIL main $N"
done; done
echo ALLDONE
