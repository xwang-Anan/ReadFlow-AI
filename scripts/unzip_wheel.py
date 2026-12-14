import glob
import os
import zipfile

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
wheels = os.path.join(root, ".tmp", "wheels")
dest = os.path.join(root, ".tmp", "pylibs")
os.makedirs(dest, exist_ok=True)

for whl in glob.glob(os.path.join(wheels, "*.whl")):
    print("unzip:", os.path.basename(whl))
    with zipfile.ZipFile(whl) as z:
        z.extractall(dest)
print("done ->", dest)
