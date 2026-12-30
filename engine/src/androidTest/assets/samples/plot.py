import math


def response(c, vmax=2.4, km=6.0):
    """Michaelis-Menten current for a concentration."""
    return vmax * c / (km + c)  # µA


for c in range(0, 21, 2):
    print(c, round(response(c), 3))
